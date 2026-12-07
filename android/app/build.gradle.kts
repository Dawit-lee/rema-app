plugins {
    id("com.android.application")
}

// 폰이 처음 연결할 레마 서버 주소. 앱 화면에서 바꿀 수 있다.
val serverUrl = providers.gradleProperty("remaServerUrl").getOrElse("https://rema.sarl")

// 출시(플레이스토어) 서명: 업로드 키 정보는 저장소 밖 ~/.gradle/gradle.properties 에 둔다.
// 없으면 release 빌드는 서명 없이 만들어진다. 등록 방법은 docs/플레이스토어_등록.md
val uploadKeystore = providers.gradleProperty("remaUploadKeystore")

android {
    namespace = "app.rema.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.rema.android"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "0.7.1"
        buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")
    }

    signingConfigs {
        if (uploadKeystore.isPresent) {
            create("release") {
                storeFile = file(uploadKeystore.get())
                storePassword = providers.gradleProperty("remaUploadStorePassword").get()
                keyAlias = providers.gradleProperty("remaUploadKeyAlias").getOrElse("rema")
                keyPassword = providers.gradleProperty("remaUploadKeyPassword").get()
                // 원스토어 시스템 검증이 JAR(v1) 서명을 읽을 수 있게 v1도 함께 넣는다
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
