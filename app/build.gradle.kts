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
        // Debug builds may also use `supabase start` on this computer. A release build refuses that address when it runs.
        require(projectUrl.isEmpty() || projectUrl.matches(Regex("https://[a-z0-9-]+[.]supabase[.]co|http://(127[.]0[.]0[.]1|10[.]0[.]2[.]2):[0-9]{2,5}"))) {
            "Use the HTTPS project URL for SUPABASE_URL."
        }
        require(publicKey.isEmpty() || publicKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))) {
            "Only a Supabase publishable client key can be packaged in the app."
        }
        buildConfigField("String", "PROJECT_URL", "\"$projectUrl\"")
        buildConfigField("String", "PUBLIC_KEY", "\"$publicKey\"")
        versionCode = 6
        versionName = "4.0.0"
        // Services the app talks to directly. Each can be replaced by a paid or self-hosted one without a code change.
        fun setting(name: String, normal: String) = providers.environmentVariable(name).orNull?.trim()?.trimEnd('/')?.ifEmpty { null } ?: normal
        fun service(name: String, normal: String) = setting(name, normal).also { require(it.matches(Regex("https://[^\\s\"\\\\]+"))) { "$name needs an https address." } }
        buildConfigField("String", "ROUTING_URL", "\"${service("CHHUTI_ROUTING_URL", "https://routing.openstreetmap.de")}\"")
        buildConfigField("String", "MAP_LIGHT", "\"${service("CHHUTI_MAP_LIGHT", "https://tiles.openfreemap.org/styles/liberty")}\"")
        buildConfigField("String", "MAP_DARK", "\"${service("CHHUTI_MAP_DARK", "https://tiles.openfreemap.org/styles/dark")}\"")
        buildConfigField("String", "USER_AGENT", "\"${setting("CHHUTI_USER_AGENT", "Chhuti/$versionName (https://github.com/zarifceo/chhuti)").replace(Regex("[^ -~]|[\"\\\\]"), "")}\"")
        // The Google listing button only makes sense once the server has a key for it.
        buildConfigField("boolean", "LISTINGS", "${setting("CHHUTI_LISTINGS", "false") == "true"}")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The map library is native code. 32-bit Intel phones have not been sold for years.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    androidResources { localeFilters += listOf("en", "bn") }
    // The language can be changed inside the app, so Google Play must deliver both to every phone.
    bundle { language { enableSplit = false } }

    // The upload key never enters the repository. Without these variables a release build stays unsigned.
    val keyFile = providers.environmentVariable("CHHUTI_KEYSTORE").orNull
    if (!keyFile.isNullOrBlank()) signingConfigs.create("upload") {
        storeFile = file(keyFile)
        storePassword = providers.environmentVariable("CHHUTI_KEYSTORE_PASSWORD").orNull
        keyAlias = providers.environmentVariable("CHHUTI_KEY_ALIAS").orNull
        keyPassword = providers.environmentVariable("CHHUTI_KEY_PASSWORD").orNull
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("upload")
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
            assets.srcDir(layout.buildDirectory.dir("generated/content"))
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

// Entry rules, guides and reference data are reviewed as plain files and packaged as they are.
val copyContent = tasks.register<Sync>("copyContent") {
    for (folder in listOf("countries", "destinations", "data")) from(rootProject.layout.projectDirectory.dir(folder)) { into(folder); exclude("**/*.md") }
    into(layout.buildDirectory.dir("generated/content"))
}

tasks.named("preBuild").configure {
    dependsOn(copyContent)
}

// A release that can't sign anybody in must not leave this computer by accident.
val releaseUrl = providers.environmentVariable("SUPABASE_URL").orElse("")
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    doFirst { require(!releaseUrl.get().startsWith("http://")) { "A release needs the hosted project's HTTPS address in SUPABASE_URL." } }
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
    implementation("org.maplibre.gl:android-sdk:12.3.1")
    // Already part of the map library. Named here so that its requests can carry this app's own User-Agent.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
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
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
