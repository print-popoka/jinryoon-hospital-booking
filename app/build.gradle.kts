plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.hospitalbooking"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.hospitalbooking"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Base / Before 는 같은 코드베이스의 두 플레이버다. 결함은 DefectFlags 가 BuildConfig.DEFECTS_ON 으로 켠다.
    buildFeatures {
        buildConfig = true
    }
    flavorDimensions += "defects"
    productFlavors {
        create("base") {
            dimension = "defects"
            buildConfigField("boolean", "DEFECTS_ON", "false")
        }
        create("before") {
            dimension = "defects"
            buildConfigField("boolean", "DEFECTS_ON", "true")
        }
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

// 명세 2절과 완료 조건 10: Compose 관련 의존성 금지.
// AndroidX lifecycle이 전이 의존성으로 끌어오는 Compose 애노테이션 아티팩트(@Stable 등)를 차단한다.
// 애노테이션 전용이라 런타임에 없어도 동작에 영향이 없다.
configurations.all {
    exclude(group = "androidx.compose.runtime")
}

dependencies {
    implementation(libs.activity)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    implementation(libs.recyclerview)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.espresso.contrib)
    androidTestImplementation(libs.ext.junit)
}