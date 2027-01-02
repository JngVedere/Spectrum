// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import java.io.IOException;
import java.util.*;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds the obfuscated names the hooks use in another build of an app. R8 renames classes and members but keeps the code, so
 * assets/names.txt (made by names.py, which explains the clues) has hashes of method bodies without those names. Both must
 * hash the same way.
 */
public final class NameFinder {
  private static final long PRIME = 0x100000001b3L;
  private static final int TYPE = 0, FIELD = 1, METHOD = 2;

  private record Clue(String key, int place, int group) {}

  private record Sighting(String key, long hash, String answer, boolean own, int group) {}

  /** "class" or "class member" as written in the clue lines, to the same in this APK. What isn't certain is left out. */
  public static Map<String, String> find(String apk, List<String> lines) throws IOException {
    Map<Long, List<Clue>> clues = new HashMap<>();
    Map<String, Map<Integer, Integer>> counts = new HashMap<>();
    for (String line : lines) {
      String[] parts = line.split("=", 2);
      String[] groups = parts[1].split("\\|", -1);
      for (int group = 0; group < groups.length; group++) {
        for (String clue : groups[group].trim().split("\\s+")) {
          if (clue.isEmpty()) continue;
          String[] c = clue.split(":");
          clues.computeIfAbsent(Long.parseUnsignedLong(c[0], 16), k -> new ArrayList<>())
              .add(new Clue(parts[0], Integer.parseInt(c[1]), group));
          counts.computeIfAbsent(parts[0], k -> new HashMap<>()).merge(group, 1, Integer::sum);
        }
      }
    }
    List<Sighting> seen = new ArrayList<>();
    try (ZipFile zip = new ZipFile(apk)) {
      List<ZipEntry> files = new ArrayList<>();
      ZipEntry file;
      while ((file = zip.getEntry("classes" + (files.isEmpty() ? "" : files.size() + 1) + ".dex")) != null) files.add(file);
      IntStream.range(0, files.size()).parallel().mapToObj(i -> {
        try (var in = zip.getInputStream(files.get(i))) {
          ThemeDex dex = ThemeDex.parse(in.readAllBytes());
          return dex == null ? List.<Sighting>of() : new NameFinder(dex).scan(clues);
        } catch (IOException e) {
          throw new java.io.UncheckedIOException(e);
        }
      }).forEachOrdered(found -> { synchronized (seen) { seen.addAll(found); } });
    } catch (java.io.UncheckedIOException e) {
      throw e.getCause();
    }
    return decide(seen, counts);
  }

  /** Each | group votes independently; different resolved answers leave the key unresolved. */
  private static Map<String, String> decide(List<Sighting> seen, Map<String, Map<Integer, Integer>> counts) {
    Map<String, Map<Integer, Map<Long, Set<Sighting>>>> byKey = new HashMap<>();
    for (Sighting s : seen)
      byKey.computeIfAbsent(s.key, k -> new HashMap<>())
          .computeIfAbsent(s.group, k -> new HashMap<>())
          .computeIfAbsent(s.hash, k -> new HashSet<>()).add(s);
    Map<String, String> names = new TreeMap<>();
    byKey.forEach((key, groups) -> {
      Set<String> found = new HashSet<>();
      for (var group : groups.entrySet()) {
        Map<String, Integer> votes = new HashMap<>();
        for (Set<Sighting> one : group.getValue().values())
          if (one.size() == 1)
            for (Sighting s : one) votes.merge(s.answer, s.own && key.contains(" ") ? 2 : 1, Integer::sum);
        int first = 0, second = 0;
        String best = null;
        for (var vote : votes.entrySet())
          if (vote.getValue() > first) {
            second = first;
            first = vote.getValue();
            best = vote.getKey();
          } else second = Math.max(second, vote.getValue());
        int count = counts.getOrDefault(key, Map.of()).getOrDefault(group.getKey(), 0);
        if (best != null && first >= Math.min(2, count) && first >= 3 * second) found.add(best);
      }
      if (found.size() == 1) names.put(key, found.iterator().next());
    });
    return names;
  }

  private final ThemeDex dex;
  private final int fieldsAt;
  private final long[] strings, types, fields, methods; // Hashes, 0 until needed.
  private long[] refs = new long[256];

  private NameFinder(ThemeDex dex) {
    this.dex = dex;
    fieldsAt = dex.bb.getInt(84);
    strings = new long[dex.strSize];
    types = new long[dex.typeSize];
    fields = new long[dex.bb.getInt(80)];
    methods = new long[dex.methSize];
  }

  private List<Sighting> scan(Map<Long, List<Clue>> clues) {
    List<Sighting> out = new ArrayList<>();
    dex.forEachClass((type, data) -> dex.forEachMethod(data, (method, code) -> {
      long hash = body(method, code);
      for (Clue clue : clues.getOrDefault(hash, List.of())) {
        long ref = clue.place < 0 ? (long) METHOD << 32 | method : refs[clue.place];
        int kind = (int) (ref >> 32), id = (int) ref;
        String owner = dex.typeAt(kind == TYPE ? id : dex.bb.getShort(at(kind, id)) & 0xffff), name = owner.replaceFirst("^\\[+", "");
        name = name.substring(1, name.length() - 1).replace('/', '.');
        if (clue.key.contains(" ")) name += " " + dex.stringAt(dex.bb.getInt(at(kind, id) + 4));
        out.add(new Sighting(clue.key, hash, name, clue.place < 0, clue.group));
      }
    }));
    return out;
  }

  private int at(int kind, int id) {
    return (kind == FIELD ? fieldsAt : dex.methOff) + 8 * id;
  }

  /** The body's hash. {@link #refs} then has the names in it. */
  private long body(int method, int code) {
    var bb = dex.bb;
    int size = bb.getInt(code + 12), base = code + 16, count = 0;
    long h = text(shape(dex.methodProtoIdx(method)));
    for (int i = 0; i < size; ) {
      int at = base + 2 * i, unit = bb.getShort(at) & 0xffff;
      if (unit == 0x100) { i += (bb.getShort(at + 2) & 0xffff) * 2 + 4; continue; }
      if (unit == 0x200) { i += (bb.getShort(at + 2) & 0xffff) * 4 + 2; continue; }
      if (unit == 0x300) { i += (bb.getInt(at + 4) * (bb.getShort(at + 2) & 0xffff) + 1) / 2 + 4; continue; }
      int op = unit & 0xff, length = DexFormat.opLen(op), next = length > 1 ? bb.getShort(at + 2) & 0xffff : 0;
      h = (h ^ (op == 0x1b ? 0x1a : op)) * PRIME; // Both load a text; which one depends on its number.
      int kind = op == 0x1c || op >= 0x1f && op <= 0x25 && op != 0x21 ? TYPE
          : op >= 0x52 && op <= 0x6d ? FIELD
          : op >= 0x6e && op <= 0x72 || op >= 0x74 && op <= 0x78 ? METHOD : -1;
      if (kind >= 0) {
        if (count == refs.length) refs = Arrays.copyOf(refs, 2 * count);
        refs[count++] = (long) kind << 32 | next;
        h = (h ^ ref(kind, next)) * PRIME;
      } else if (op == 0x1a || op == 0x1b) {
        int id = op == 0x1a ? next : bb.getInt(at + 2);
        if (strings[id] == 0) strings[id] = text(dex.stringAt(id));
        h = (h ^ strings[id]) * PRIME;
      } else if (op == 0x12) h = (h ^ unit >> 12) * PRIME;
      else if (op == 0x13) h = (h ^ next) * PRIME;
      else if (op == 0x14 && bb.get(at + 5) != 0x7f) h = (h ^ bb.getInt(at + 2) & 0xffffffffL) * PRIME; // Not resource numbers.
      i += length;
    }
    return h;
  }

  private long ref(int kind, int id) {
    long[] known = kind == TYPE ? types : kind == FIELD ? fields : methods;
    if (known[id] != 0) return known[id];
    if (kind == TYPE) return known[id] = text(plain(dex.typeAt(id)));
    int at = at(kind, id), second = dex.bb.getShort(at + 2) & 0xffff;
    String owner = plain(dex.typeAt(dex.bb.getShort(at) & 0xffff));
    return known[id] = text(owner + "." + (owner.equals("X") ? "?" : dex.stringAt(dex.bb.getInt(at + 4))) + ":"
        + (kind == FIELD ? plain(dex.typeAt(second)) : shape(second)));
  }

  private String shape(int proto) {
    StringBuilder out = new StringBuilder("(");
    int params = dex.bb.getInt(dex.protoOff + 12 * proto + 8);
    for (int i = 0, n = dex.protoParamCount(proto); i < n; i++) out.append(plain(dex.typeAt(dex.bb.getShort(params + 4 + 2 * i) & 0xffff)));
    return out.append(')').append(plain(dex.typeAt(dex.protoRetTypeIdx(proto)))).toString();
  }

  /** The type if it is Android's own, else "X": one build may keep the name of a class that another renames. */
  private static String plain(String type) {
    int array = 0;
    while (type.charAt(array) == '[') array++;
    return type.charAt(array) != 'L' || type.startsWith("Landroid/", array) || type.startsWith("Ljava/", array)
        || type.startsWith("Ljavax/", array) || type.startsWith("Lorg/json/", array) ? type : type.substring(0, array) + "X";
  }

  /** FNV-1a. */
  private static long text(String text) {
    long h = 0xcbf29ce484222325L;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      h = (h ^ c & 0xff) * PRIME;
      h = (h ^ c >> 8) * PRIME;
    }
    return h;
  }
}
