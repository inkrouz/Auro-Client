// Lets Settings > Global Resources work while a world or server is open.
#include <android/log.h>
#include <jni.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <cstring>

#include "pl/memory/Hook.hpp"

namespace {

// GeneralSettingsScreenController constructor in libminecraftpe.so,
// build id fe42af0577971740c92ff18cd32978ef4287d824.
constexpr uintptr_t kOffset = 0x9e42724;
// Its first instructions: on any other build they differ and nothing is hooked.
constexpr uint32_t kExpected[] = {0xa9ba7bfd, 0xa9016ffc, 0xa90267fa, 0xa9035ff8, 0xa90457f6, 0xa9054ff4, 0x910003fd, 0xd12243ff, 0xd53bd048, 0x2a0503f9, 0xaa0403f7, 0xf90017e8, 0x2a0303f5, 0xaa0103f8, 0xf9401508, 0x2a0203f6, 0xaa0003f3, 0xf81f03a8, 0xa9405028, 0xa90953e8, 0xb4000094, 0x91002281, 0x52800020, 0x9775e27c, 0x910243e1, 0xaa1303e0, 0x97f890a2, 0x12000339, 0x120002b5, 0x120002da, 0xb4000174, 0x91002281};

using Ctor = void *(*)(void *, void *, bool, bool, void *, bool, void *, void *);
Ctor original = nullptr;

// Diagnostics: how often the settings screen was built and with which flags.
std::atomic<int> calls{0};
std::atomic<int> lastFlags{0};

void *detour(void *self, void *model, bool isGlobal, bool reloadOnExit, void *packId, bool flag,
             void *a6, void *a7) {
    lastFlags = (isGlobal ? 1 : 0) | (reloadOnExit ? 2 : 0);
    ++calls;
    if (!isGlobal) {  // opened from inside a world
        isGlobal = true;
        reloadOnExit = true;
    }
    return original(self, model, isGlobal, reloadOnExit, packId, flag, a6, a7);
}

int findGame(dl_phdr_info *info, size_t, void *out) {
    if (!info->dlpi_name || !std::strstr(info->dlpi_name, "libminecraftpe.so")) return 0;
    *static_cast<uintptr_t *>(out) = info->dlpi_addr;
    return 1;
}

// "+" on an available pack is shown by a check that requires isPreGame():
// `tbz w0, #0, <return false>` right after that call. It becomes a NOP.
constexpr uintptr_t kCanAddOffset = 0x9ccd270;
constexpr uint32_t kCanAdd[] = {0xf9400415, 0xb9400033, 0xf945aaa0, 0xb40000a0, 0xf9400008, 0xf9401908, 0xd63f0100, 0x370003a0, 0xf944f2a0, 0x97f64bb0, 0x36000340, 0xf9450aa0, 0xf94522b6};
constexpr size_t kPreGameBranch = 10;  // index in kCanAdd

bool showAddButton(uintptr_t base) {
    auto *code = reinterpret_cast<uint32_t *>(base + kCanAddOffset);
    if (std::memcmp(code, kCanAdd, sizeof(kCanAdd)) != 0) return false;
    uint32_t *branch = code + kPreGameBranch;
    const auto size = static_cast<uintptr_t>(sysconf(_SC_PAGESIZE));
    auto *page = reinterpret_cast<void *>(reinterpret_cast<uintptr_t>(branch) & ~(size - 1));
    if (mprotect(page, size, PROT_READ | PROT_WRITE | PROT_EXEC) != 0) return false;
    *branch = 0xd503201f;  // nop
    mprotect(page, size, PROT_READ | PROT_EXEC);
    __builtin___clear_cache(reinterpret_cast<char *>(branch), reinterpret_cast<char *>(branch + 1));
    return true;
}

// Selecting a pack still shows no "Activate" button: other checks in the same screen
// code ask isPreGame() too. Every call to it near the "+" check becomes `mov w0, #1`.
constexpr uintptr_t kScanRadius = 0x10000;
std::atomic<int> preGamePatched{0};

void forcePreGame(uintptr_t base) {
    // The function called right before the patched branch is isPreGame().
    const uintptr_t call = base + kCanAddOffset + (kPreGameBranch - 1) * 4;
    const uint32_t bl = kCanAdd[kPreGameBranch - 1];
    const auto displacement = static_cast<int32_t>(bl << 6) >> 6;  // signed imm26
    const uintptr_t isPreGame = call + static_cast<intptr_t>(displacement) * 4;

    const auto size = static_cast<uintptr_t>(sysconf(_SC_PAGESIZE));
    const uintptr_t middle = base + kCanAddOffset;
    for (uintptr_t at = middle - kScanRadius; at < middle + kScanRadius; at += 4) {
        auto *code = reinterpret_cast<uint32_t *>(at);
        const uint32_t word = *code;
        if ((word & 0xfc000000) != 0x94000000) continue;  // not a BL
        const auto imm = static_cast<int32_t>(word << 6) >> 6;
        if (at + static_cast<intptr_t>(imm) * 4 != isPreGame) continue;
        auto *page = reinterpret_cast<void *>(at & ~(size - 1));
        if (mprotect(page, size, PROT_READ | PROT_WRITE | PROT_EXEC) != 0) continue;
        *code = 0x52800020;  // mov w0, #1
        mprotect(page, size, PROT_READ | PROT_EXEC);
        __builtin___clear_cache(reinterpret_cast<char *>(code), reinterpret_cast<char *>(code + 1));
        ++preGamePatched;
    }
    __android_log_print(ANDROID_LOG_INFO, "AuroHooks", "isPreGame calls patched: %d",
                        preGamePatched.load());
}

}  // namespace

// 0 = installed, 1 = game library not found, 2 = other game build, 3 = hook failed,
// 4 = the "+" button patch failed.
extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativeInstall(JNIEnv *, jclass) {
    if (original) return 0;
    uintptr_t base = 0;
    dl_iterate_phdr(findGame, &base);
    if (!base) return 1;
    auto *target = reinterpret_cast<void *>(base + kOffset);
    if (std::memcmp(target, kExpected, sizeof(kExpected)) != 0) return 2;
    bool ok = pl::memory::hook(target, reinterpret_cast<void *>(&detour),
                               reinterpret_cast<void **>(&original)) == 0;
    __android_log_print(ANDROID_LOG_INFO, "AuroHooks", "Settings hook installed: %d", ok);
    if (!ok) return 3;
    if (!showAddButton(base)) return 4;
    forcePreGame(base);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativePatched(JNIEnv *, jclass) {
    return preGamePatched.load();
}

// Call count in the upper bits, last original flags in the lower two.
extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativeState(JNIEnv *, jclass) {
    return (calls.load() << 2) | lastFlags.load();
}
