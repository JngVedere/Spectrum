// SPDX-License-Identifier: GPL-3.0-only
package dev.opd.spectrum.google;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Low-level DEX header, ULEB128 and Dalvik bytecode length helpers shared by pure-Java DEX scanners. */
public final class DexFormat {
  private static final int[] OP_LEN = new int[256];

  static {
    Arrays.fill(OP_LEN, 1);
    int[] len2 = {
      0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1a, 0x1c, 0x1f, 0x20, 0x22, 0x23, 0x29, 0xfe, 0xff
    };
    for (int op : len2) OP_LEN[op] = 2;
    for (int op = 0x2d; op <= 0x3d; op++) OP_LEN[op] = 2;
    for (int op = 0x44; op <= 0x6d; op++) OP_LEN[op] = 2;
    for (int op = 0x90; op <= 0xaf; op++) OP_LEN[op] = 2;
    for (int op = 0xd0; op <= 0xe2; op++) OP_LEN[op] = 2;
    int[] len3 = {
      0x03, 0x06, 0x09, 0x14, 0x17, 0x1b, 0x24, 0x25, 0x26, 0x2a, 0x2b, 0x2c, 0xfc, 0xfd
    };
    for (int op : len3) OP_LEN[op] = 3;
    for (int op = 0x6e; op <= 0x72; op++) OP_LEN[op] = 3;
    for (int op = 0x74; op <= 0x78; op++) OP_LEN[op] = 3;
    OP_LEN[0xfa] = 4; // invoke-polymorphic (45cc)
    OP_LEN[0xfb] = 4; // invoke-polymorphic/range (4rcc)
    OP_LEN[0x18] = 5; // const-wide (51l)
  }

  private DexFormat() {}

  /** Instruction length in 16-bit code units for opcode byte {@code op & 0xff}. */
  public static int opLen(int op) {
    return OP_LEN[op & 0xff];
  }

  /** True when {@code dex} is at least header-sized (112 bytes) and starts with {@code dex\n}. */
  public static boolean hasMagic(byte[] dex) {
    return dex != null
        && dex.length >= 112
        && dex[0] == 'd'
        && dex[1] == 'e'
        && dex[2] == 'x'
        && dex[3] == '\n';
  }

  /** Bounds check for a fixed-width DEX section table without 32-bit overflow. */
  public static boolean validTable(int len, int size, int off, int elemBytes) {
    if (size < 0) return false;
    if (size == 0) return true;
    if (off < 0) return false;
    return (long) off + (long) size * elemBytes <= len;
  }

  /**
   * Length in 16-bit code units of a Dalvik payload pseudo-instruction ({@code 0x0100},
   * {@code 0x0200}, {@code 0x0300}), {@code 0} for a regular instruction, or {@code -1} if
   * truncated or overflowing {@code insnsSize}.
   */
  public static int payloadStep(ByteBuffer bb, int base, int i, int insnsSize, int u) {
    if (u == 0x0100) {
      if (i + 2 > insnsSize) return -1;
      int sz = bb.getShort(base + (i + 1) * 2) & 0xffff;
      long step = (long) sz * 2L + 4L;
      return (step <= 0 || i + step > insnsSize) ? -1 : (int) step;
    }
    if (u == 0x0200) {
      if (i + 2 > insnsSize) return -1;
      int sz = bb.getShort(base + (i + 1) * 2) & 0xffff;
      long step = (long) sz * 4L + 2L;
      return (step <= 0 || i + step > insnsSize) ? -1 : (int) step;
    }
    if (u == 0x0300) {
      if (i + 4 > insnsSize) return -1;
      int ew = bb.getShort(base + (i + 1) * 2) & 0xffff;
      int cnt = bb.getInt(base + (i + 2) * 2);
      if (cnt < 0) return -1;
      long step = ((long) cnt * (long) ew + 1L) / 2L + 4L;
      return (step <= 0 || i + step > insnsSize) ? -1 : (int) step;
    }
    return 0;
  }

  /** Decodes an unsigned LEB128 integer, advancing {@code pos[0]}, or returns {@code -1} on malformed input. */
  public static int uleb(byte[] buf, int[] pos) {
    int res = 0, shift = 0, p = pos[0];
    while (p < buf.length && shift < 35) {
      int b = buf[p++] & 0xff;
      res |= (b & 0x7f) << shift;
      if ((b & 0x80) == 0) {
        pos[0] = p;
        return res;
      }
      shift += 7;
    }
    pos[0] = p;
    return -1;
  }
}
