#!/usr/bin/env python3
"""Writes layout.inc: the code of the Bluetooth functions our codecs call, replace or copy the object layout of.

    python layout.py libbluetooth_jni.so > layout.inc

Addresses are left out, so builds that only moved the functions compare equal. layout.cpp has the same rule.
"""
import lzma, re, struct, sys

# Every member of the codec classes shows the layout, except the ones that only print or serve LHDC.
MEMBERS = re.compile(r"_ZNK?(15A2dpCodecConfig|18A2dpCodecConfigExt|10A2dpCodecs)(?!.*(codecConfig2Str|debug_codec_dump|OfLHDC))")
USED = """_Z10osi_mallocm _Z13AVDT_StartReqPhh _Z15avdt_scb_by_hdlh _Z16AVDT_WriteReqOpthP6BT_HDRjhh _Z16SDP_AddAttributejthjPh
_Z16SDP_CreateRecordv _Z17bta_av_conn_cbackhRK10RawAddresshP10tAVDT_CTRLh _Z17l2cu_build_headerP8tL2C_LCBthh
_Z21A2DP_BuildCodecHeaderPKhP6BT_HDRt _Z23A2DP_GetPacketTimestampPKhS0_Pj _Z23l2cu_send_peer_echo_rspP8tL2C_LCBhPht
_Z24A2DP_GetEncoderInterfacePKh _Z24l2c_link_check_send_pktsP8tL2C_LCBtP6BT_HDR
_Z24l2cu_find_lcb_by_bd_addrRK10RawAddress13tBT_TRANSPORT _Z25SDP_AddServiceClassIdListjtPt
_Z26A2DP_VendorInitCodecConfig23btav_a2dp_codec_index_tP14AvdtpSepConfig _Z27A2DP_VendorSourceCodecIndexPKh
_Z29A2DP_IsVendorSourceCodecValidPKh _Z30A2DP_VendorGetEncoderInterfacePKh _Z34oplus_l2c_main_handle_echo_commandP8tL2C_LCBhhPht
_ZdlPvm""".split()
PROVIDER = re.compile(r"_ZN(6vendor4qcom)?9bluetooth5audio(4aidl)?4a2dp(8provider10codec_info|8provider14supports_codec|11setup_codec|13start_session|11end_session)E")


def sections(elf):
    at, = struct.unpack_from("<Q", elf, 40)
    count, names = struct.unpack_from("<HH", elf, 60)
    table = [struct.unpack_from("<IIQQQQIIQQ", elf, at + 64 * i) for i in range(count)]
    base = table[names][4]
    return {elf[base + s[0]:elf.index(b"\0", base + s[0])].decode(): s for s in table}, table


def functions(elf):
    named, table = sections(elf)
    found = {}
    for kind in (".symtab", ".dynsym"):
        if kind not in named: continue
        s = named[kind]
        strings = table[s[6]][4]
        for at in range(s[4], s[4] + s[5], 24):
            name, info, _, _, value, size = struct.unpack_from("<IBBHQQ", elf, at)
            if info & 15 == 2 and value and size:
                found[elf[strings + name:elf.index(b"\0", strings + name)].decode()] = value, size
    return found


def fnv(words):
    """The code without addresses: pages, jumps, and the low part of an address built from a page."""
    pages, h = set(), 0xcbf29ce484222325
    for w in words:
        if w & 0x9f000000 == 0x90000000: pages.add(w & 31); w &= 0x9f00001f
        elif w & 0x9f000000 == 0x10000000: w &= 0x9f00001f
        elif w & 0x7c000000 == 0x14000000: w &= 0xfc000000
        elif (w & 0xffc00000 == 0x91000000 or w & 0x3b000000 == 0x39000000) and w >> 5 & 31 in pages: w &= ~(0xfff << 10)
        h = (h ^ w) * 0x100000001b3 & 0xffffffffffffffff
    return h


def main():
    elf = open(sys.argv[1], "rb").read()
    named, _ = sections(elf)
    debug = named[".gnu_debugdata"]
    found = functions(lzma.decompress(elf[debug[4]:debug[4] + debug[5]])) | functions(elf)
    text = named[".text"]
    missing = [n for n in USED if n not in found]
    if missing: sys.exit("missing: " + " ".join(missing))
    print("// Made by layout.py from the Bluetooth library of OPD2515_17.0.1.201(CN01).")
    for name in sorted(n for n in found if n in USED or MEMBERS.match(n) or PROVIDER.match(n)):
        value, size = found[name]
        if not text[3] <= value < text[3] + text[5]: sys.exit("not code: " + name)
        words = struct.unpack_from("<%dI" % (size // 4), elf, value - text[3] + text[4])
        print('{"%s", %d, 0x%016xULL},' % (name, len(words), fnv(words)))


main()
