plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yangshengzhou.moline.dwg"
    compileSdk = 36
    ndkVersion = "26.1.10909125"

    defaultConfig {
        minSdk = 26
        ndk {
            // 模拟器 x86_64 必须；真机 arm64 为主
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                // LibreDWG 只需读；关闭写/JSON/LTO，放宽告警，规避 Android 工具链差异
                arguments += listOf(
                    "-DLIBREDWG_LIBONLY=ON",
                    "-DLIBREDWG_DISABLE_WRITE=ON",
                    "-DLIBREDWG_DISABLE_JSON=ON",
                    "-DDISABLE_WERROR=ON",
                    "-DENABLE_LTO=OFF",
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":cad-core"))
    implementation(project(":parser-dxf"))
}
