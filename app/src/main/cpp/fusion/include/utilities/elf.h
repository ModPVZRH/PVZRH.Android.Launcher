#ifndef FUSION_ELF_H
#define FUSION_ELF_H

#include <cstdint>
#include <string>

// Resolve a unique, defined function in matching ELF files. Reject missing or
// mismatched GNU build IDs, malformed symbols and targets outside executable code.
uintptr_t get_function_rva_from_files(const char* library_path, const char* symbol_path,
                                      const char* target_symbol);

// Inspect the files without loading any library into the game process.
std::string get_unity_build(const char* path);
struct UnitySymbols {
    std::string build_id;
    uintptr_t invoke = 0;
    uintptr_t path_check = 0;
};
UnitySymbols resolve_unity_symbols(const char* library, const char* symbols, bool online);

#endif // FUSION_ELF_H
