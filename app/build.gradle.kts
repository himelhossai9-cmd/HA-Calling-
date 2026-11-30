plugins {
    alias(libs.plugins.android.application)[span_7](start_span)[span_7](end_span)
    alias(libs.plugins.kotlin.compose)[span_8](start_span)[span_8](end_span)
    alias(libs.plugins.google.devtools.ksp)[span_9](start_span)[span_9](end_span)
}

android {
    namespace = "com.example[span_10](start_span)[span_11](start_span)[span_12](start_span)"[span_10](end_span)[span_11](end_span)[span_12](end_span)
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }[span_13](start_span)[span_13](end_span)[span_14](start_span)[span_14](end_span)[span_15](start_span)[span_15](end_span)
    }

    defaultConfig {
        applicationId = "com.aistudio.nexcall.vxrkqm[span_16](start_span)[span_17](start_span)[span_18](start_span)"[span_16](end_span)[span_17](end_span)[span_18](end_span)
        minSdk = 24[span_19](start_span)[span_19](end_span)[span_20](start_span)[span_20](end_span)[span_21](start_span)[span_21](end_span)
        targetSdk = 36[span_22](start_span)[span_22](end_span)[span_23](start_span)[span_23](end_span)[span_24](start_span)[span_24](end_span)
        versionCode = 1[span_25](start_span)[span_25](end_span)[span_26](start_span)[span_26](end_span)[span_27](start_span)[span_27](end_span)
        versionName = "1.0[span_28](start_span)[span_29](start_span)[span_30](start_span)"[span_28](end_span)[span_29](end_span)[span_30](end_span)

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner[span_31](start_span)[span_32](start_span)"[span_31](end_span)[span_32](end_span)
    }

    buildTypes {
        release {
            isCrunchPngs = false[span_33](start_span)[span_33](end_span)[span_34](start_span)[span_34](end_span)[span_35](start_span)[span_35](end_span)[span_36](start_span)[span_36](end_span)[span_37](start_span)[span_37](end_span)
            isMinifyEnabled = false[span_38](start_span)[span_38](end_span)[span_39](start_span)[span_39](end_span)[span_40](start_span)[span_40](end_span)[span_41](start_span)[span_41](end_span)[span_42](start_span)[span_42](end_span)
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )[span_43](start_span)[span_43](end_span)[span_44](start_span)[span_44](end_span)[span_45](start_span)[span_45](end_span)[span_46](start_span)[span_46](end_span)[span_47](start_span)[span_47](end_span)
        }
        debug {
        }[span_48](start_span)[span_48](end_span)[span_49](start_span)[span_49](end_span)[span_50](start_span)[span_50](end_span)[span_51](start_span)[span_51](end_span)[span_52](start_span)[span_52](end_span)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11[span_53](start_span)[span_53](end_span)[span_54](start_span)[span_54](end_span)[span_55](start_span)[span_55](end_span)[span_56](start_span)[span_56](end_span)[span_57](start_span)[span_57](end_span)
        targetCompatibility = JavaVersion.VERSION_11[span_58](start_span)[span_58](end_span)[span_59](start_span)[span_59](end_span)[span_60](start_span)[span_60](end_span)[span_61](start_span)[span_61](end_span)[span_62](start_span)[span_62](end_span)
    }

    buildFeatures {
        compose = true[span_63](start_span)[span_63](end_span)[span_64](start_span)[span_64](end_span)[span_65](start_span)[span_65](end_span)[span_66](start_span)[span_66](end_span)[span_67](start_span)[span_67](end_span)
        buildConfig = true[span_68](start_span)[span_68](end_span)[span_69](start_span)[span_69](end_span)[span_70](start_span)[span_70](end_span)[span_71](start_span)[span_71](end_span)[span_72](start_span)[span_72](end_span)
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }[span_73](start_span)[span_73](end_span)[span_74](start_span)[span_74](end_span)[span_75](start_span)[span_75](end_span)[span_76](start_span)[span_76](end_span)[span_77](start_span)[span_77](end_span)
    }

    dependenciesInfo {
        includeInApk = false[span_78](start_span)[span_78](end_span)[span_79](start_span)[span_79](end_span)[span_80](start_span)[span_80](end_span)[span_81](start_span)[span_81](end_span)[span_82](start_span)[span_82](end_span)
        includeInBundle = true[span_83](start_span)[span_83](end_span)[span_84](start_span)[span_84](end_span)[span_85](start_span)[span_85](end_span)[span_86](start_span)[span_86](end_span)[span_87](start_span)[span_87](end_span)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))[span_88](start_span)[span_88](end_span)[span_89](start_span)[span_89](end_span)
    implementation(libs.androidx.activity.compose)[span_90](start_span)[span_90](end_span)
    implementation(libs.androidx.compose.material.icons.core)[span_91](start_span)[span_91](end_span)
    implementation(libs.androidx.compose.material.icons.extended)[span_92](start_span)[span_92](end_span)
}
