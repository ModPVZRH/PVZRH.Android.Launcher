/* ELF padding and code cave injection utilities. */

#include "startup_timing.h"
#include <dlfcn.h>
#include <fstream>
#include <elf.h>
#include <unistd.h>
#include <cstring>
#include <sys/stat.h>
#include <sstream>
#include <vector>
#include <android/log.h>

#define TAG "LibraryUtils"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#if defined(__aarch64__)
using Elf_Ehdr_t = Elf64_Ehdr;
using Elf_Phdr_t = Elf64_Phdr;
using Elf_Addr_t  = Elf64_Addr;
using Elf_Xword_t = Elf64_Xword;
#else
using Elf_Ehdr_t = Elf32_Ehdr;
using Elf_Phdr_t = Elf32_Phdr;
using Elf_Addr_t  = Elf32_Addr;
using Elf_Xword_t = Elf32_Xword;
#endif

struct PaddedOpenResult {
    void *handle;
    void *base;
    size_t pool_base;
    size_t pool_size;
};

namespace {
std::string game_stamp, pending_marker, pending_key;

// Both APK libraries and the private working file have kernel-maintained inode/ctime.
// A write followed by restoring the original mtime must still invalidate the record.
std::string identity(const char *path) {
    struct stat st{};
    if (stat(path, &st) || !S_ISREG(st.st_mode) || st.st_size <= 0) return {};
    std::ostringstream id;
    id << path << ':' << st.st_dev << ':' << st.st_ino << ':' << st.st_size
       << ':' << st.st_mtim.tv_sec << ':' << st.st_mtim.tv_nsec
       << ':' << st.st_ctim.tv_sec << ':' << st.st_ctim.tv_nsec;
    return id.str();
}
}

void begin_library_cache(const std::string &gameStamp) {
    game_stamp = gameStamp;
    pending_marker.clear();
    pending_key.clear();
}

// Consume the old marker on every launch. Only a successfully bound library is reusable.
void commit_library_cache() {
    if (pending_key.empty()) return;
    const auto temp = pending_marker + ".tmp";
    std::ofstream output(temp, std::ios::trunc);
    output << pending_key;
    output.close();
    if (!output || rename(temp.c_str(), pending_marker.c_str()) != 0) {
        unlink(temp.c_str());
        LOGI("Cannot persist private library cache, will rebuild on next launch");
    }
    pending_key.clear();
}

static PaddedOpenResult padded_write_elf_impl(const char *library_name,
                                              const char *temp_path,
                                              size_t pool_size,
                                              bool load_now)
{
    auto page_size = sysconf(_SC_PAGESIZE);

    auto align_up = [](Elf_Addr_t addr, Elf_Xword_t align) {
        return (addr + align - 1) & ~(align - 1);
    };

    std::ifstream file(library_name, std::ios::binary);
    if (!file) {
        LOGE("Failed to open file: %s", library_name);
        return {nullptr, nullptr, 0, 0};
    }

    // Read ELF header
    Elf_Ehdr_t elf_header{};
    file.read(reinterpret_cast<char *>(&elf_header), sizeof(elf_header));
    if (file.gcount() != sizeof(elf_header) || elf_header.e_type != ET_DYN ||
        memcmp(elf_header.e_ident, ELFMAG, SELFMAG) || !elf_header.e_phnum ||
        elf_header.e_phentsize != sizeof(Elf_Phdr_t) || page_size <= 0) {
        LOGE("Invalid ELF file: %s", library_name);
        return {nullptr, nullptr, 0, 0};
    }

    // Read program headers
    file.seekg(static_cast<long long>(elf_header.e_phoff), std::ios::beg);
    std::vector<Elf_Phdr_t> headers(elf_header.e_phnum);
    auto phdrs = headers.data();
    file.read(reinterpret_cast<char *>(phdrs),
              elf_header.e_phnum * sizeof(Elf_Phdr_t));
    if (file.gcount() != static_cast<std::streamsize>(
            elf_header.e_phnum * sizeof(Elf_Phdr_t))) {
        LOGE("Failed to read PHDRs from file: %s", library_name);
        return {nullptr, nullptr, 0, 0};
    }

    // Find the last program segment and the base vaddr
    Elf_Phdr_t *last_phdr = &phdrs[0];
    Elf_Addr_t base_vaddr = 0xFFFFFFFF;

    for (int i = 0; i < elf_header.e_phnum; ++i) {
        const auto &ph = phdrs[i];
        if (ph.p_type == PT_LOAD) {
            if (ph.p_vaddr < base_vaddr)
                base_vaddr = ph.p_vaddr;
            if (ph.p_vaddr + ph.p_memsz > last_phdr->p_vaddr + last_phdr->p_memsz)
                last_phdr = &phdrs[i];
        }
    }

    // Calculate pool offset (end of last segment, page-aligned)
    Elf_Addr_t segment_end = last_phdr->p_vaddr + last_phdr->p_memsz;
    segment_end = align_up(segment_end, page_size);
    Elf_Addr_t pool_offset = segment_end - base_vaddr;

    // Pad the last segment
    last_phdr->p_memsz = align_up(last_phdr->p_memsz + pool_size, page_size);
    Elf_Addr_t new_segment_end = last_phdr->p_vaddr + last_phdr->p_memsz;
    size_t new_pool_size = new_segment_end - segment_end;

    const std::string destination(temp_path);
    const auto source = identity(library_name);
    const auto marker = destination + ".ready";
    const bool cacheable = !load_now && !source.empty() && !game_stamp.empty() && game_stamp != "unknown";
    const auto key = "v1:arm64-v8a:" + game_stamp + ":" + std::to_string(page_size) + ":" +
                     std::to_string(pool_size) + ":" + source + ":";
    bool hit = false;
    if (!load_now) {
        const auto current = identity(temp_path);
        std::ifstream record(marker);
        std::string saved;
        hit = cacheable && !current.empty() && std::getline(record, saved) && saved == key + current;
        if (unlink(marker.c_str()) && errno != ENOENT) {
            LOGE("Cannot invalidate private library cache");
            return {};
        }
    }
    if (!hit) {
        const auto staged = destination + ".partial";
        std::ofstream output(staged, std::ios::binary | std::ios::trunc);
        if (!output) {
            LOGE("Failed to open working copy: %s", staged.c_str());
            return {};
        }
        file.seekg(0, std::ios::beg);
        std::vector<char> buffer(128 * 1024);
        while (file && output) {
            file.read(buffer.data(), buffer.size());
            output.write(buffer.data(), file.gcount());
        }
        output.seekp(elf_header.e_phoff, std::ios::beg);
        output.write(reinterpret_cast<char *>(phdrs), elf_header.e_phnum * sizeof(Elf_Phdr_t));
        output.close();
        struct stat src{}, dst{};
        if (!file.eof() || file.bad() || !output || stat(library_name, &src) || stat(staged.c_str(), &dst) ||
            src.st_size != dst.st_size || source != identity(library_name) ||
            rename(staged.c_str(), temp_path)) {
            unlink(staged.c_str());
            LOGE("Incomplete IL2CPP working copy");
            return {};
        }
    }
    if (!load_now) {
        const auto current = identity(temp_path);
        if (cacheable && !current.empty()) {
            pending_marker = marker;
            pending_key = key + current;
        }
        record_startup_timing(hit ? "libraryCache hit" : "libraryCache miss");
        return {nullptr, nullptr, (size_t)pool_offset, new_pool_size};
    }

    // Load the patched ELF
    void *handle = dlopen(temp_path, RTLD_GLOBAL | RTLD_NOW);
    if (!handle) {
        LOGE("dlopen failed for %s: %s", temp_path, dlerror());
        return {nullptr, nullptr, 0, 0};
    }

    // Resolve base address via dladdr
    Dl_info info{};
    void *sym = dlsym(handle, "il2cpp_init");
    if (!sym || !dladdr(sym, &info) || !info.dli_fbase) {
        LOGE("dladdr(il2cpp_init) failed for %s", temp_path);
        return {nullptr, nullptr, 0, 0};
    }
    size_t trampoline_base =
        reinterpret_cast<uintptr_t>(info.dli_fbase) + pool_offset;

    LOGI("Padded ELF: pool at 0x%zx, size %zu",
         trampoline_base, new_pool_size);

    return {handle, info.dli_fbase, trampoline_base, new_pool_size};
}

PaddedOpenResult padded_write_elf(const char *library_name,
                                  const char *temp_path,
                                  size_t pool_size)
{
    return padded_write_elf_impl(library_name, temp_path, pool_size, false);
}

PaddedOpenResult padded_dlopen(const char *library_name,
                               const char *temp_path,
                               size_t pool_size)
{
    return padded_write_elf_impl(library_name, temp_path, pool_size, true);
}
