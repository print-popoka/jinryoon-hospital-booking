// 접근성 서비스 하네스. 앱(:app)과 별도 APK. 프레임워크 API만 쓴다(의존성 0).
// 스파이크(:harness-spike)를 키운 것이며 스파이크는 증거로 동결한다.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.hospitalharness"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.hospitalharness"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.2"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
