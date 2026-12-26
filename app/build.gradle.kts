plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "app.chhuti"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.chhuti"
        minSdk = 26
        targetSdk = 36
        val projectUrl = providers.environmentVariable("SUPABASE_URL").orNull.orEmpty().trim().trimEnd('/')
        val publicKey = providers.environmentVariable("SUPABASE_PUBLISHABLE_KEY").orNull.orEmpty().trim()
        require(projectUrl.isEmpty() || projectUrl.matches(Regex("https://[a-z0-9-]+[.]supabase[.]co"))) {
            "Use the HTTPS project URL for SUPABASE_URL."
        }
        require(publicKey.isEmpty() || publicKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))) {
            "Only a Supabase publishable client key can be packaged in the app."
        }
        buildConfigField("String", "PROJECT_URL", "\"$projectUrl\"")
        buildConfigField("String", "PUBLIC_KEY", "\"$publicKey\"")
        versionCode = 5
        versionName = "3.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    sourceSets {
        getByName("test").java.srcDir("src/sharedTest/java")
        getByName("androidTest").java.srcDir("src/sharedTest/java")
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/countryAssets"))
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            it.inputs.property("onlineTests", providers.environmentVariable("CHHUTI_ONLINE_TESTS").orElse("0"))
            // Keep Robolectric's downloaded SDKs in a writable build cache.
            it.systemProperty("user.home", gradle.gradleUserHomeDir.absolutePath)
            for (key in listOf("https.proxyHost", "https.proxyPort", "http.nonProxyHosts")) {
                System.getProperty(key)?.let { value -> it.systemProperty(key, value) }
            }
        }
    }
}

val copyCountryFiles = tasks.register<Copy>("copyCountryFiles") {
    from(rootProject.layout.projectDirectory.dir("countries"))
    into(layout.buildDirectory.dir("generated/countryAssets/countries"))
}

tasks.named("preBuild").configure {
    dependsOn(copyCountryFiles)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("androidx.core:core-ktx:1.16.0")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
}
