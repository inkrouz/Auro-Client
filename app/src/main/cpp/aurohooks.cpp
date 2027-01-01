// Lets Settings > Global Resources work while a world or server is open.
#include <android/log.h>
#include <jni.h>
#include <link.h>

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

void *detour(void *self, void *model, bool isGlobal, bool reloadOnExit, void *packId, bool flag,
             void *a6, void *a7) {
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

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_org_levimc_launcher_core_minecraft_AuroHooks_nativeInstall(JNIEnv *, jclass) {
    if (original) return JNI_TRUE;
    uintptr_t base = 0;
    dl_iterate_phdr(findGame, &base);
    if (!base) return JNI_FALSE;
    auto *target = reinterpret_cast<void *>(base + kOffset);
    if (std::memcmp(target, kExpected, sizeof(kExpected)) != 0) {
        __android_log_write(ANDROID_LOG_WARN, "AuroHooks", "Unknown game build, not hooking");
        return JNI_FALSE;
    }
    bool ok = pl::memory::hook(target, reinterpret_cast<void *>(&detour),
                               reinterpret_cast<void **>(&original)) == 0;
    __android_log_print(ANDROID_LOG_INFO, "AuroHooks", "Settings hook installed: %d", ok);
    return ok ? JNI_TRUE : JNI_FALSE;
}
