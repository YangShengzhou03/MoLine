// 内核调用的原生外壳，Kotlin 侧见 OdaNative.kt。
//
// 内核把失败写成 C++ 异常抛出（授权校验不过即 throw OdError）。它自己静态链接了
// libc++ / libunwind，异常一旦跨过内核与我们的边界就会落到两套 unwinder 上，在
// personality 例程里崩到 pc=0，所以这里不接异常，而是在 init 调用前后接管 SIGABRT：
// 内核最终走 std::terminate → abort()，由长跳把失败退回 Java，进程得以存活。
#include <jni.h>
#include <dlfcn.h>
#include <signal.h>
#include <setjmp.h>
#include <unistd.h>
#include <ucontext.h>
#include <android/log.h>
#include <cstdint>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "Moline/OdaNative", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "Moline/OdaNative", __VA_ARGS__)

namespace {

const char* const kLibName = "libmodou_jni.so";
const char* const kInitSymbol = "Java_com_modouengine_cadview_ModouDwgJni_init";

sigjmp_buf g_jump;
// 只有armed的那一次 init 允许长跳，其它来源的 abort 仍按默认行为终止进程
thread_local bool g_armed = false;

// 按地址解析日志，仅用于 abort 现场定位；access() 用得着 unistd.h
void logFrame(int idx, void* addr) {
    Dl_info info;
    if (dladdr(addr, &info) != 0 && info.dli_fname != nullptr) {
        unsigned long off = static_cast<unsigned long>(
            reinterpret_cast<char*>(addr) - reinterpret_cast<char*>(info.dli_fbase));
        LOGI("  bt#%-2d %s+0x%lx  (%s)", idx, info.dli_fname, off,
             info.dli_sname ? info.dli_sname : "?");
    } else {
        LOGI("  bt#%-2d %p", idx, addr);
    }
}

// abort 现场回溯：先用 ucontext 拿 PC，再走帧指针链
void dumpAbortSite(void* ucontext) {
    if (ucontext != nullptr) {
        ucontext_t* uc = reinterpret_cast<ucontext_t*>(ucontext);
        void* pc = reinterpret_cast<void*>(uc->uc_mcontext.pc);
        LOGI("abort pc=%p", pc);
        logFrame(0, pc);
        // 帧指针链：x29 指向上一帧的 (fp, lr) 对
        uintptr_t fp = uc->uc_mcontext.regs[29];
        for (int i = 1; i < 12 && fp != 0; i++) {
            uintptr_t* frame = reinterpret_cast<uintptr_t*>(fp);
            void* lr = reinterpret_cast<void*>(frame[1]);
            logFrame(i, lr);
            uintptr_t next = frame[0];
            if (next <= fp) break;
            fp = next;
        }
    }
}

extern "C" void OdaAbortHandler(int sig, siginfo_t* info, void* ucontext) {
    if (g_armed) {
        g_armed = false;
        LOGE("SIGABRT caught, dumping abort site:");
        dumpAbortSite(ucontext);
        siglongjmp(g_jump, 1);
    }
    signal(sig, SIG_DFL);
    raise(sig);
}

// Java 侧 System.loadLibrary 已装载过内核，只取句柄，不重复装入第二份
void* kernelLib() {
    static void* handle = [] {
        void* loaded = dlopen(kLibName, RTLD_NOLOAD | RTLD_NOW);
        if (loaded != nullptr) {
            LOGI("kernel already loaded: %p", loaded);
            return loaded;
        }
        const char* err1 = dlerror();
        LOGE("RTLD_NOLOAD miss: %s", err1 ? err1 : "(null)");
        void* fresh = dlopen(kLibName, RTLD_NOW);
        if (fresh == nullptr) {
            const char* err2 = dlerror();
            LOGE("dlopen(%s) failed: %s", kLibName, err2 ? err2 : "(null)");
        } else {
            LOGI("dlopen(%s) ok: %p", kLibName, fresh);
        }
        return fresh;
    }();
    return handle;
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_yangshengzhou_moline_oda_OdaNative_initSafe(JNIEnv* env, jobject, jstring dataDir) {
    void* lib = kernelLib();
    if (lib == nullptr) {
        LOGE("kernelLib() returned null, abort init");
        return nullptr;
    }
    auto init = reinterpret_cast<jboolean (*)(JNIEnv*, jclass, jstring)>(
        dlsym(lib, kInitSymbol));
    if (init == nullptr) {
        LOGE("dlsym(%s) failed: %s", kInitSymbol, dlerror());
        return nullptr;
    }
    LOGI("dlsym ok: %s -> %p", kInitSymbol, reinterpret_cast<void*>(init));

    const char* dirPath = env->GetStringUTFChars(dataDir, nullptr);
    LOGI("initSafe dataDir=%s", dirPath ? dirPath : "(null)");
    if (dirPath != nullptr && access(dirPath, R_OK) != 0) {
        LOGE("dataDir not readable: %s", dirPath);
    }

    struct sigaction sa = {};
    sa.sa_sigaction = OdaAbortHandler;
    sa.sa_flags = SA_SIGINFO;
    sigemptyset(&sa.sa_mask);
    struct sigaction previous = {};
    if (sigaction(SIGABRT, &sa, &previous) != 0) {
        LOGE("sigaction(SIGABRT) failed");
        return nullptr;
    }
    // 长跳返回后自动变量值不再可靠，只能用 volatile 承载结果
    volatile jboolean ok = JNI_FALSE;
    volatile bool aborted = false;
    if (sigsetjmp(g_jump, 1) == 0) {
        g_armed = true;
        LOGI("calling kernel init ...");
        ok = init(env, nullptr, dataDir);
        g_armed = false;
        LOGI("kernel init returned %d", static_cast<int>(ok));
    } else {
        aborted = true;
        LOGE("kernel init aborted via SIGABRT (longjmp)");
    }
    sigaction(SIGABRT, &previous, nullptr);
    if (dirPath != nullptr) env->ReleaseStringUTFChars(dataDir, dirPath);
    if (ok == JNI_TRUE) {
        LOGI("initSafe -> \"active\"");
        return env->NewStringUTF("active");
    }
    LOGE("initSafe -> null (aborted=%d)", aborted ? 1 : 0);
    return nullptr;
}
