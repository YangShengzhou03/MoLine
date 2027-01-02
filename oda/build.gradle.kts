plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yangshengzhou.moline.oda"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        ndk {
            // ODA 内核只提供 arm64-v8a 预编译库，其余 ABI 走 ModouKernel.isAvailable 降级
            abiFilters += listOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // 内核调用外壳：把内核抛出的 C++ 异常接在 native 层，不让它 terminate 整个进程
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
}
