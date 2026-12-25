plugins { id("com.android.application") }

android {
    namespace = "com.electrosat.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.electrosat.launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = 35
        versionName = "1.0.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
