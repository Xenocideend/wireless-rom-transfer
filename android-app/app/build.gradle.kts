plugins {
    id("com.android.application")
}

android {
    namespace = "com.xenocideend.wirelessromtransfer"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.xenocideend.wirelessromtransfer"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
