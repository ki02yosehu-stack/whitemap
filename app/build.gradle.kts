import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.whitemap.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.whitemap.app"
        minSdk = 26
        // Google Play は 2026-08-31 から、新規アプリと更新に Android 16 (API 36) 以上を求めている
        targetSdk = 36
        versionCode = 4
        versionName = "0.4.0"
    }

    signingConfigs {
        // GitHub 版の鍵。どこでビルドしても同じ署名になるよう、鍵をリポジトリに入れてある。
        // 署名が変わると上書きインストールできず、入れ直しで記録が消えてしまうため。
        // この鍵は公開されているので、GitHub 版にだけ使う（Google Play 版には使わない）。
        create("shared") {
            storeFile = file("whitemap.keystore")
            storePassword = "whitemap"
            keyAlias = "whitemap"
            keyPassword = "whitemap"
        }
        // Google Play 版のアップロード鍵。鍵ファイルとパスワードはリポジトリに入れず、
        // 環境変数（CI では GitHub Secrets）から読む。docs/play/README.md を参照。
        // 鍵がない環境では作らない（play 版のリリースは未署名のまま出力され、ほかのビルドは通常どおり）。
        playUploadKeystore()?.let { store ->
            create("playUpload") {
                storeFile = store
                storePassword = secret("PLAY_UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = secret("PLAY_UPLOAD_KEY_ALIAS")
                keyPassword = secret("PLAY_UPLOAD_KEY_PASSWORD") ?: secret("PLAY_UPLOAD_KEYSTORE_PASSWORD")
            }
        }
    }

    flavorDimensions += "store"
    productFlavors {
        // GitHub Releases で配る版（whitemap.apk）。いままでと同じパッケージ名・同じ署名。
        create("github") {
            dimension = "store"
            applicationId = "com.whitemap.app"
            signingConfig = signingConfigs.getByName("shared")
        }
        // Google Play で配る版（AAB）。パッケージ名は公開後に変えられない。
        create("play") {
            dimension = "store"
            applicationId = "com.ki02yosehu.whitemap"
            signingConfig = signingConfigs.findByName("playUpload")
        }
    }

    buildTypes {
        debug {
            // 手元で入れて試すためのビルドは、どちらの版も GitHub 版の鍵で署名する
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 署名は版ごと（productFlavors）に決める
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
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // Robolectric の描画状態がテスト間で残らないよう、テストクラスごとに JVM を分ける
            test.forkEvery = 1
            // Robolectric の Android ランタイム jar を事前に置いたディレクトリから読む場合:
            //   ./gradlew test -Probolectric.dependency.dir=/path/to/jars
            providers.gradleProperty("robolectric.dependency.dir").orNull?.let { dir ->
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", dir)
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/** 環境変数か Gradle プロパティ（~/.gradle/gradle.properties など）から読む。空なら null。 */
fun secret(name: String): String? =
    (System.getenv(name) ?: providers.gradleProperty(name).orNull)?.takeIf { it.isNotBlank() }

/**
 * Play のアップロード鍵のファイル。
 * - PLAY_UPLOAD_KEYSTORE_FILE: 手元にある鍵ファイルの場所
 * - PLAY_UPLOAD_KEYSTORE_BASE64: 鍵ファイルを base64 にした文字列（GitHub Secrets 用）。build/ の中に書き戻して使う
 */
fun playUploadKeystore(): File? {
    if (secret("PLAY_UPLOAD_KEYSTORE_PASSWORD") == null || secret("PLAY_UPLOAD_KEY_ALIAS") == null) return null
    secret("PLAY_UPLOAD_KEYSTORE_FILE")?.let { path -> return file(path).takeIf { it.isFile } }
    val encoded = secret("PLAY_UPLOAD_KEYSTORE_BASE64") ?: return null
    val out = layout.buildDirectory.file("play-upload/upload.jks").get().asFile
    out.parentFile.mkdirs()
    out.writeBytes(Base64.getMimeDecoder().decode(encoded))
    return out
}
