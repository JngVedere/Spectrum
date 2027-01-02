#!/usr/bin/env python3
"""Makes assets/names.txt: how to find the obfuscated names of names.txt in another build of an app.

    python -I names.py out.txt com.android.launcher=OplusLauncher.apk ...      from the verified firmware's apps
    python -I names.py --find out.txt com.android.launcher=other.apk           what NameFinder.java will answer
    python -I names.py --extend BASE KEYS.tsv OUT.txt package=apk ...          merge verified keys into BASE

R8 renames classes, methods and fields but keeps the code. So a clue is a method body without those names, as a hash that only one
method of the app has, and which of the names in that body is the wanted one (-1: the method itself).
"""
import hashlib, re, struct, sys, zipfile
from collections import Counter, defaultdict

CLUES = 12
OP = [1] * 256
for size, ops in ((2, [2, 5, 8, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23, 0x29, 0xfe, 0xff, *range(0x2d, 0x3e),
                       *range(0x44, 0x6e), *range(0x90, 0xb0), *range(0xd0, 0xe3)]),
                  (3, [3, 6, 9, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c, 0xfc, 0xfd, *range(0x6e, 0x73), *range(0x74, 0x79)]),
                  (4, [0xfa, 0xfb]), (5, [0x18])):
    for op in ops: OP[op] = size
MASK, PRIME = (1 << 64) - 1, 0x100000001b3


def text_hash(text):
    h = 0xcbf29ce484222325
    for b in text.encode("utf-16-le", "surrogatepass"): h = (h ^ b) * PRIME & MASK
    return h


def plain(type_):
    """The type if it is Android's own, else "X": one build may keep the name of a class that another renames. As in NameFinder.java."""
    base = type_.lstrip("[")
    own = base[0] != "L" or base.startswith(("Landroid/", "Ljava/", "Ljavax/", "Lorg/json/"))
    return type_ if own else type_[:len(type_) - len(base)] + "X"


def uleb(b, p):
    r = s = 0
    while True:
        x = b[p]; p += 1; r |= (x & 127) << s
        if x < 128: return r, p
        s += 7


def mutf8(b, p):
    n, p = uleb(b, p)
    end = b.index(0, p)
    raw = b[p:end]
    if len(raw) == n: return raw.decode("ascii", "replace")
    out, i = [], 0
    while i < len(raw):
        a = raw[i]
        if a < 0x80: out.append(a); i += 1
        elif a & 0xe0 == 0xc0: out.append((a & 0x1f) << 6 | raw[i + 1] & 0x3f); i += 2
        else: out.append((a & 15) << 12 | (raw[i + 1] & 0x3f) << 6 | raw[i + 2] & 0x3f); i += 3
    return struct.pack("<%dH" % len(out), *out).decode("utf-16-le", "surrogatepass")


class Dex:
    def __init__(self, b):
        self.b = b
        (self.strings, self.string_at, types, type_at, _, self.proto_at, _, self.field_at, _, self.method_at,
         self.classes, self.class_at) = struct.unpack_from("<12I", b, 0x38)
        self.cache = {}
        self.types = [self.string(i) for i in struct.unpack_from("<%dI" % types, b, type_at)]
        self.type_hash, self.string_hash, self.refs, self.protos = {}, {}, {}, {}

    def string(self, i):
        if i not in self.cache: self.cache[i] = mutf8(self.b, struct.unpack_from("<I", self.b, self.string_at + 4 * i)[0])
        return self.cache[i]

    def proto(self, i):
        if i not in self.protos:
            _, ret, at = struct.unpack_from("<3I", self.b, self.proto_at + 12 * i)
            params = [self.types[x] for x in struct.unpack_from("<%dH" % struct.unpack_from("<I", self.b, at)[0], self.b, at + 4)] if at else []
            self.protos[i] = "".join(params), self.types[ret], "(" + "".join(map(plain, params)) + ")" + plain(self.types[ret])
        return self.protos[i]

    def ref(self, kind, i):
        """(hash without renamed names, owner, member name, parameters or None)"""
        key = kind, i
        if key not in self.refs:
            if kind == "t": self.refs[key] = text_hash(plain(self.types[i])), self.types[i], None, None
            else:
                owner, second, name = struct.unpack_from("<HHI", self.b, (self.field_at if kind == "f" else self.method_at) + 8 * i)
                owner, name, shown = self.types[owner], self.string(name), plain(self.types[owner])
                params, shape = (None, plain(self.types[second])) if kind == "f" else (self.proto(second)[0], self.proto(second)[2])
                self.refs[key] = text_hash(shown + "." + ("?" if shown == "X" else name) + ":" + shape), owner, name, params
        return self.refs[key]

    def body(self, method, code):
        """The body's hash, its length and the names in it."""
        _, proto, _ = struct.unpack_from("<HHI", self.b, self.method_at + 8 * method)
        n, = struct.unpack_from("<I", self.b, code + 12)
        w = struct.unpack_from("<%dH" % n, self.b, code + 16)
        h, refs, i, count = text_hash(self.proto(proto)[2]), [], 0, 0
        while i < n:
            u = w[i]
            if u == 0x100: i += w[i + 1] * 2 + 4; continue
            if u == 0x200: i += w[i + 1] * 4 + 2; continue
            if u == 0x300: i += ((w[i + 2] | w[i + 3] << 16) * w[i + 1] + 1) // 2 + 4; continue
            op = u & 255
            h = (h ^ (0x1a if op == 0x1b else op)) * PRIME & MASK # Both load a text; which one depends on its number.
            count += 1
            more = None
            if op in (0x1a, 0x1b):
                s = w[i + 1] | (w[i + 2] << 16 if op == 0x1b else 0)
                if s not in self.string_hash: self.string_hash[s] = text_hash(self.string(s))
                more = self.string_hash[s]
            elif op == 0x12: more = u >> 12
            elif op == 0x13: more = w[i + 1]
            elif op == 0x14 and w[i + 2] >> 8 != 0x7f: more = w[i + 1] | w[i + 2] << 16
            elif op in (0x1c, 0x1f, 0x20, 0x22, 0x23, 0x24, 0x25): refs.append(("t", w[i + 1]))
            elif 0x52 <= op <= 0x6d: refs.append(("f", w[i + 1]))
            elif 0x6e <= op <= 0x72 or 0x74 <= op <= 0x78: refs.append(("m", w[i + 1]))
            if op in (0x1c, 0x1f, 0x20, 0x22, 0x23, 0x24, 0x25) or 0x52 <= op <= 0x6d or 0x6e <= op <= 0x72 or 0x74 <= op <= 0x78:
                more = self.ref(*refs[-1])[0]
            if more is not None: h = (h ^ more) * PRIME & MASK
            i += OP[op]
        return h, count, refs

    def bodies(self):
        for i in range(self.classes):
            p = struct.unpack_from("<I", self.b, self.class_at + 32 * i + 24)[0]
            if not p: continue
            sizes = []
            for _ in range(4): x, p = uleb(self.b, p); sizes.append(x)
            for _ in range(2 * (sizes[0] + sizes[1])): _, p = uleb(self.b, p)
            for size in sizes[2:]:
                method = 0
                for _ in range(size):
                    step, p = uleb(self.b, p); _, p = uleb(self.b, p); code, p = uleb(self.b, p)
                    method += step
                    if code: yield method, code


def dexes(apk):
    with zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", name): yield Dex(z.read(name))


def clean(type_): return type_.lstrip("[")


def build(apk):
    """As AppBuild.print: this very build uses the names as written."""
    with zipfile.ZipFile(apk) as z:
        crc = {i.filename: i.CRC for i in z.infolist()}
    n = 1
    while "classes%d.dex" % (n + 1) in crc: n += 1
    return hashlib.sha256("".join("%08x" % crc["classes%s.dex" % (i or "")] for i in [0, *range(2, n + 1)]).encode()).hexdigest()[:16]


def wanted():
    apps, cls = defaultdict(list), None
    for line in open(re.sub(r"names\.py$", "names.txt", __file__), encoding="utf-8"):
        if line[0] in "#\n": continue
        if line[0] != " ": app = line.strip(); continue
        cls, *members = line.split()
        type_ = "L" + cls.replace(".", "/") + ";"
        apps[app].append((cls, type_, None, None))
        for m in members:
            name, _, params = m.partition("(")
            apps[app].append((cls + " " + name, type_, name, params[:-1] if "(" in m else None))
    return apps


def make(app, apk, targets):
    seen, places = Counter(), []
    by_class, by_member = defaultdict(list), defaultdict(list)
    for key, type_, name, params in targets: (by_class[type_] if name is None else by_member[type_, name, params]).append(key)
    for dex in dexes(apk):
        for method, code in dex.bodies():
            h, count, refs = dex.body(method, code)
            seen[h] += 1
            for k, ref in enumerate([("m", method)] + refs, -1):
                _, owner, name, params = dex.ref(*ref)
                for key in by_class.get(clean(owner), ()): places.append((key, h, k, count))
                if name is not None:
                    for key in by_member.get((owner, name, params), ()): places.append((key, h, k, count))
    clues = {}
    for key, h, k, count in sorted(places, key=lambda p: (p[3], p[1], p[2])):
        if seen[h] == 1 and h not in [c[0] for c in clues.setdefault(key, [])] and count >= 4: clues[key].append((h, k))
    out = [app + " " + build(apk)]
    for key, *_ in targets:
        found = clues.get(key, [])
        if len(found) > CLUES: found = [found[i * (len(found) - 1) // (CLUES - 1)] for i in range(CLUES)] # Short and long bodies.
        print("%-20s %-60s %s" % (app[-20:], key, len(found) or "NO CLUE"), file=sys.stderr)
        out.append(" " + key + "=" + " ".join("%016x:%d" % c for c in found))
    return out


def parse_target(replace):
    parts = replace.split()
    if len(parts) == 1: return parts[0], None, None, parts[0]
    if len(parts) != 2: raise ValueError("bad replacement key")
    owner, member = parts
    if "(" not in member: return owner, member, None, owner + " " + member
    name, rest = member.split("(", 1)
    if not rest.endswith(")"): raise ValueError("bad method params")
    return owner, name, rest[:-1], owner + " " + name


def extend_clues(rhs, old_hashes, clues):
    """Add a build's clues; use an independent group only when the whole set is new and disjoint."""
    fresh, seen, all_new = [], set(old_hashes), bool(clues)
    for t in clues:
        h = t.split(":", 1)[0]
        if h in old_hashes: all_new = False
        if h not in seen: seen.add(h); fresh.append(t)
    if not fresh: return rhs, [], set(old_hashes)
    sep = "|" if all_new and len(fresh) == len(clues) else " "
    return rhs + sep + " ".join(fresh), fresh, seen


def extend(base_path, keys_path, out_path, apks):
    lines = open(base_path, encoding="utf-8").read().splitlines(keepends=True)
    block, hashes, pkg = defaultdict(dict), defaultdict(set), None
    for i, raw in enumerate(lines):
        line = raw.rstrip("\r\n")
        if not line or line[0] == "#": continue
        if line[0] != " ": pkg = line.split()[0]; continue
        if pkg and "=" in line:
            key, rhs = line[1:].split("=", 1); block[pkg][key] = i
            hashes[pkg, key] |= {t.split(":", 1)[0] for g in rhs.split("|") for t in g.split()}
    apk_list = defaultdict(list)
    for arg in apks:
        app, apk = arg.split("=", 1); apk_list[app].append((apk, build(apk)))
    rows, bad, seen_old, seen_new = [], [], set(), {}
    for n, raw in enumerate(open(keys_path, encoding="utf-8-sig"), 1):
        line = raw.rstrip("\r\n")
        if not line.strip() or line.startswith("#"): continue
        cols = line.split("\t")
        if len(cols) != 4: bad.append((n, "expected 4 TAB fields")); continue
        app, fp, old, replace = cols
        try: owner, member, params, ident = parse_target(replace)
        except ValueError as e: bad.append((n, str(e))); continue
        matches = [apk for apk, f in apk_list.get(app, ()) if f == fp]
        if not matches: bad.append((n, "fingerprint/package mismatch")); continue
        if old not in block.get(app, {}): bad.append((n, "existing key missing")); continue
        if (app, fp, old) in seen_old or (app, fp, replace) in seen_new and seen_new[app, fp, replace] != old:
            bad.append((n, "duplicate/conflicting key")); continue
        seen_old.add((app, fp, old)); seen_new[app, fp, replace] = old
        rows.append((app, fp, matches[0], old, owner, member, params))
    if bad:
        for n, why in bad: print("line %d: %s" % (n, why), file=sys.stderr)
        sys.exit(1)
    groups = defaultdict(list)
    for r in rows: groups[r[0], r[1], r[2]].append(r)
    for (app, fp, apk), group in groups.items():
        targets = [(old, "L" + owner.replace(".", "/") + ";", member, params)
                   for _, _, _, old, owner, member, params in group]
        got = {l[1:].split("=", 1)[0]: l.split("=", 1)[1].split()
               for l in make(app, apk, targets)[1:] if l.startswith(" ")}
        for _, _, _, old, owner, member, params in group:
            i = block[app][old]
            raw = lines[i]; line = raw.rstrip("\r\n"); ending = raw[len(line):] or "\n"
            key, rhs = line[1:].split("=", 1); rhs = rhs.strip()
            new_rhs, fresh, hashes[app, old] = extend_clues(rhs, hashes[app, old], got.get(old, []))
            if fresh:
                lines[i] = " " + key + "=" + new_rhs + ending
    open(out_path, "w", encoding="utf-8", newline="").write("".join(lines))


def find(app, apk, lines):
    """A test of the clues and of NameFinder.java, which has the same rule for the answer."""
    clues, keys, counts = defaultdict(list), [], defaultdict(list)
    for line in lines:
        key, _, found = line.partition("=")
        keys.append(key)
        groups = found.split("|")
        for gi, group in enumerate(groups):
            toks = group.split()
            counts[key].append(len(toks))
            for c in toks:
                h, k = c.split(":"); clues[int(h, 16)].append((key, gi, int(k)))
    answers = defaultdict(lambda: defaultdict(lambda: defaultdict(set)))
    for dex in dexes(apk):
        for method, code in dex.bodies():
            h, _, refs = dex.body(method, code)
            for key, gi, k in clues.get(h, ()):
                _, owner, name, _ = dex.ref(*(("m", method) if k < 0 else refs[k]))
                answers[key][gi][h].add((clean(owner)[1:-1].replace("/", ".") + (" " + name if " " in key else ""), k < 0))
    for key in keys:
        found = set()
        for gi, count in enumerate(counts[key]):
            votes = Counter()
            for seen in answers[key][gi].values():
                if len(seen) == 1: (answer, own), = seen; votes[answer] += 2 if own and " " in key else 1
            best = votes.most_common(2)
            if best and best[0][1] >= min(2, count) and (len(best) == 1 or best[0][1] >= 3 * best[1][1]):
                found.add(best[0][0])
        print("%-60s %s" % (key, next(iter(found)) if len(found) == 1 else None))


if __name__ == "__main__":
    apps = wanted()
    if sys.argv[1] == "--extend":
        if len(sys.argv) < 5: sys.exit("usage: names.py --extend BASE KEYS.tsv OUT.txt package=apk ...")
        extend(sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5:])
    elif sys.argv[1] == "--find":
        given, app = defaultdict(list), None
        for line in open(sys.argv[2], encoding="utf-8"):
            if line[0] == " ": given[app].append(line[1:-1])
            else: app = line.split()[0]
        for arg in sys.argv[3:]:
            app, apk = arg.split("=", 1); print("==", app); find(app, apk, given[app])
    else:
        out = []
        for arg in sys.argv[2:]:
            app, apk = arg.split("=", 1); out += make(app, apk, apps[app])
        open(sys.argv[1], "w", encoding="utf-8", newline="\n").write("\n".join(out) + "\n")
