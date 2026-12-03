plugins {
    id("mihon.library")
}

android {
    namespace = "eu.davidea.flexibleadapter"

    defaultConfig {
        // SelectableAdapter logs this on start-up
        buildConfigField("String", "VERSION_NAME", "\"5.1.0\"")
        consumerProguardFiles("proguard-rules.pro")
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation(androidx.recyclerview)
    implementation(androidx.annotation)
    implementation(androidx.corektx)
}
