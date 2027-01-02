// Whether another firmware's Bluetooth library is the one our codecs were made for, where it matters: the functions they
// call, replace or copy the object layout of have the same code. Everything else in the file may differ.

#include <elf.h>
#include <fcntl.h>
#include <jni.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include "elf_symbols.h"

namespace {
struct Function {
    const char* name;
    uint32_t words;
    uint64_t hash;
};
constexpr Function kFunctions[] = {
#include "layout.inc"
};
constexpr size_t kCount = sizeof(kFunctions) / sizeof(kFunctions[0]);

// As fnv() in layout.py.
uint64_t hash(const uint8_t* code, uint32_t words) {
    uint32_t pages = 0;
    uint64_t h = 0xcbf29ce484222325ULL;
    for (uint32_t i = 0; i < words; ++i) {
        uint32_t w;
        memcpy(&w, code + i * 4, sizeof(w));
        if ((w & 0x9f000000) == 0x90000000) {
            pages |= 1U << (w & 31);
            w &= 0x9f00001f;
        } else if ((w & 0x9f000000) == 0x10000000) {
            w &= 0x9f00001f;
        } else if ((w & 0x7c000000) == 0x14000000) {
            w &= 0xfc000000;
        } else if (((w & 0xffc00000) == 0x91000000 || (w & 0x3b000000) == 0x39000000) && (pages >> (w >> 5 & 31) & 1)) {
            w &= ~(0xfffU << 10);
        }
        h = (h ^ w) * 0x100000001b3ULL;
    }
    return h;
}

// Where the file holds the code loaded at `address`, or nullptr.
const uint8_t* code_at(const uint8_t* file, size_t size, uint64_t address, uint64_t bytes) {
    Elf64_Ehdr header;
    if (size < sizeof(header)) return nullptr;
    memcpy(&header, file, sizeof(header));
    if (memcmp(header.e_ident, ELFMAG, SELFMAG) != 0 || header.e_phentsize != sizeof(Elf64_Phdr) || header.e_phoff > size ||
        header.e_phnum > (size - header.e_phoff) / sizeof(Elf64_Phdr))
        return nullptr;
    for (int i = 0; i < header.e_phnum; ++i) {
        Elf64_Phdr part;
        memcpy(&part, file + header.e_phoff + i * sizeof(part), sizeof(part));
        if (part.p_type != PT_LOAD || !(part.p_flags & PF_X) || part.p_offset > size || part.p_filesz > size - part.p_offset ||
            address < part.p_vaddr || address - part.p_vaddr > part.p_filesz || bytes > part.p_filesz - (address - part.p_vaddr))
            continue;
        return file + part.p_offset + (address - part.p_vaddr);
    }
    return nullptr;
}

// The first function that is missing or different, or nullptr.
const char* difference(const char* path) {
    static void* addresses[kCount];
    static port::SymbolQuery queries[kCount];
    for (size_t i = 0; i < kCount; ++i) queries[i] = {kFunctions[i].name, &addresses[i]};
    port::resolve_symbols(path, 0, queries, kCount);
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return "file";
    struct stat status {};
    void* map = fstat(fd, &status) == 0 && status.st_size > 0 ? mmap(nullptr, status.st_size, PROT_READ, MAP_PRIVATE, fd, 0) : MAP_FAILED;
    close(fd);
    if (map == MAP_FAILED) return "file";
    const char* different = nullptr;
    for (size_t i = 0; i < kCount && !different; ++i) {
        const uint8_t* code = addresses[i] ? code_at(static_cast<const uint8_t*>(map), status.st_size,
                reinterpret_cast<uint64_t>(addresses[i]), kFunctions[i].words * 4ULL) : nullptr;
        if (!code || hash(code, kFunctions[i].words) != kFunctions[i].hash) different = kFunctions[i].name;
    }
    munmap(map, status.st_size);
    return different;
}
}  // namespace

extern "C" JNIEXPORT jstring JNICALL Java_dev_opd_spectrum_NativeCodecs_stackDifference(JNIEnv* env, jclass, jstring path) {
    const char* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return nullptr;
    const char* different = difference(chars);
    env->ReleaseStringUTFChars(path, chars);
    return different ? env->NewStringUTF(different) : nullptr;
}
