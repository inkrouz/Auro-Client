// Lets Settings > Global Resources work while a world or server is open.
#include <android/log.h>
#include <jni.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <vector>

#include "pl/memory/Hook.hpp"

namespace {

// GeneralSettingsScreenController constructor in libminecraftpe.so,
// taken from build id fe42af0577971740c92ff18cd32978ef4287d824.
// Its first instructions, searched for by pattern so that close builds match too.
constexpr uint32_t kExpected[] = {0xa9ba7bfd, 0xa9016ffc, 0xa90267fa, 0xa9035ff8, 0xa90457f6, 0xa9054ff4, 0x910003fd, 0xd12243ff, 0xd53bd048, 0x2a0503f9, 0xaa0403f7, 0xf90017e8, 0x2a0303f5, 0xaa0103f8, 0xf9401508, 0x2a0203f6, 0xaa0003f3, 0xf81f03a8, 0xa9405028, 0xa90953e8, 0xb4000094, 0x91002281, 0x52800020, 0x9775e27c, 0x910243e1, 0xaa1303e0, 0x97f890a2, 0x12000339, 0x120002b5, 0x120002da, 0xb4000174, 0x91002281};

// Clears the parts of an instruction that move between builds: targets and offsets.
uint32_t mask(uint32_t i) {
    if ((i & 0x7c000000) == 0x14000000) return 0xfc000000;  // b, bl
    if ((i & 0x1f000000) == 0x10000000) return 0x9f00001f;  // adr, adrp
    if ((i & 0x3b000000) == 0x39000000) return 0xffc003ff;  // ldr, str
    if ((i & 0x7f800000) == 0x11000000 || (i & 0x7f800000) == 0x51000000) return 0xffc003ff;  // add, sub
    if ((i & 0x7e000000) == 0x36000000) return 0xfff8001f;  // tbz, tbnz
    if ((i & 0x7e000000) == 0x34000000 || (i & 0xff000000) == 0x54000000) return 0xff00001f;  // cbz, b.cond
    return 0xffffffff;
}

// Address of the only place in the game's code that fits the pattern, or 0 if
// there is none or more than one. The first `skip` words are not compared.
uintptr_t findUnique(const dl_phdr_info &game, const uint32_t *pattern, size_t count, size_t skip) {
    uintptr_t found = 0;
    for (int s = 0; s < game.dlpi_phnum; ++s) {
        const auto &segment = game.dlpi_phdr[s];
        if (segment.p_type != PT_LOAD || !(segment.p_flags & PF_X) || !(segment.p_flags & PF_R)) continue;
        auto *code = reinterpret_cast<const uint32_t *>(game.dlpi_addr + segment.p_vaddr);
        const size_t words = segment.p_filesz / 4;
        for (size_t at = 0; at + count <= words; ++at) {
            size_t i = skip;
            while (i < count && ((code[at + i] ^ pattern[i]) & mask(pattern[i])) == 0) ++i;
            if (i != count) continue;
            if (found) return 0;
            found = reinterpret_cast<uintptr_t>(code + at);
        }
    }
    return found;
}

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
    *static_cast<dl_phdr_info *>(out) = *info;
    return 1;
}

// "+" on an available pack is shown by a check that requires isPreGame():
// `tbz w0, #0, <return false>` right after that call. It becomes a NOP.
constexpr uint32_t kCanAdd[] = {0xf9400415, 0xb9400033, 0xf945aaa0, 0xb40000a0, 0xf9400008, 0xf9401908, 0xd63f0100, 0x370003a0, 0xf944f2a0, 0x97f64bb0, 0x36000340, 0xf9450aa0, 0xf94522b6};
constexpr size_t kPreGameBranch = 10;  // index in kCanAdd

// Every patched instruction, so the patches can be lifted while the game runs.
struct Patch {
    uint32_t *at;
    uint32_t original;
    uint32_t patched;
};
std::vector<Patch> patches;
std::mutex patchesLock;

bool writeCode(uint32_t *at, uint32_t word) {
    const auto size = static_cast<uintptr_t>(sysconf(_SC_PAGESIZE));
    auto *page = reinterpret_cast<void *>(reinterpret_cast<uintptr_t>(at) & ~(size - 1));
    if (mprotect(page, size, PROT_READ | PROT_WRITE | PROT_EXEC) != 0) return false;
    *at = word;
    mprotect(page, size, PROT_READ | PROT_EXEC);
    __builtin___clear_cache(reinterpret_cast<char *>(at), reinterpret_cast<char *>(at + 1));
    return true;
}

bool patch(uint32_t *at, uint32_t word) {
    const std::lock_guard<std::mutex> guard(patchesLock);
    const uint32_t before = *at;
    if (!writeCode(at, word)) return false;
    patches.push_back({at, before, word});
    return true;
}

bool showAddButton(uintptr_t check) {
    auto *code = reinterpret_cast<uint32_t *>(check);
    return patch(code + kPreGameBranch, 0xd503201f);  // nop
}

// Selecting a pack still shows no "Activate" button: other checks in the same screen
// code ask isPreGame() too. Every call to it near the "+" check becomes `mov w0, #1`.
constexpr uintptr_t kScanRadius = 0x10000;
std::atomic<int> preGamePatched{0};

void forcePreGame(uintptr_t check) {
    // The function called right before the patched branch is isPreGame().
    const uintptr_t call = check + (kPreGameBranch - 1) * 4;
    const uint32_t bl = *reinterpret_cast<const uint32_t *>(call);  // from this build
    const auto displacement = static_cast<int32_t>(bl << 6) >> 6;  // signed imm26
    const uintptr_t isPreGame = call + static_cast<intptr_t>(displacement) * 4;

    for (uintptr_t at = check - kScanRadius; at < check + kScanRadius; at += 4) {
        auto *code = reinterpret_cast<uint32_t *>(at);
        const uint32_t word = *code;
        if ((word & 0xfc000000) != 0x94000000) continue;  // not a BL
        const auto imm = static_cast<int32_t>(word << 6) >> 6;
        if (at + static_cast<intptr_t>(imm) * 4 != isPreGame) continue;
        if (patch(code, 0x52800020)) ++preGamePatched;  // mov w0, #1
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
    dl_phdr_info game{};
    if (!dl_iterate_phdr(findGame, &game)) return 1;
    // The first six words are skipped: another mod's hook may have replaced them.
    const uintptr_t ctor = findUnique(game, kExpected, sizeof(kExpected) / 4, 6);
    const uintptr_t check = findUnique(game, kCanAdd, sizeof(kCanAdd) / 4, 0);
    if (!ctor || !check) return 2;
    auto *target = reinterpret_cast<void *>(ctor);
    bool ok = pl::memory::hook(target, reinterpret_cast<void *>(&detour),
                               reinterpret_cast<void **>(&original)) == 0;
    __android_log_print(ANDROID_LOG_INFO, "AuroHooks", "Settings hook installed: %d", ok);
    if (!ok) return 3;
    if (!showAddButton(check)) return 4;
    forcePreGame(check);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativePatched(JNIEnv *, jclass) {
    return preGamePatched.load();
}

// true: the screen acts as in the main menu; false: the game's own code is back.
extern "C" JNIEXPORT jboolean JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativeSetPatched(JNIEnv *, jclass, jboolean on) {
    const std::lock_guard<std::mutex> guard(patchesLock);
    bool ok = !patches.empty();
    for (const Patch &p : patches) ok = writeCode(p.at, on ? p.patched : p.original) && ok;
    return ok;
}

// Build id of the loaded game, to tell which library a failure came from.
extern "C" JNIEXPORT jstring JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativeBuildId(JNIEnv *env, jclass) {
    char text[65] = "?";
    dl_phdr_info game{};
    if (!dl_iterate_phdr(findGame, &game)) return env->NewStringUTF(text);
    for (int s = 0; s < game.dlpi_phnum; ++s) {
        if (game.dlpi_phdr[s].p_type != PT_NOTE) continue;
        auto *at = reinterpret_cast<const uint8_t *>(game.dlpi_addr + game.dlpi_phdr[s].p_vaddr);
        const uint8_t *end = at + game.dlpi_phdr[s].p_memsz;
        while (at + 12 <= end) {
            auto *note = reinterpret_cast<const ElfW(Nhdr) *>(at);
            const uint8_t *desc = at + 12 + ((note->n_namesz + 3) & ~3u);
            if (note->n_type == NT_GNU_BUILD_ID) {
                for (unsigned i = 0; i < note->n_descsz && i < 4; ++i) {
                    std::snprintf(text + i * 2, 3, "%02x", desc[i]);
                }
                return env->NewStringUTF(text);
            }
            at = desc + ((note->n_descsz + 3) & ~3u);
        }
    }
    return env->NewStringUTF(text);
}

// Call count in the upper bits, last original flags in the lower two.
extern "C" JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativeState(JNIEnv *, jclass) {
    return (calls.load() << 2) | lastFlags.load();
}
