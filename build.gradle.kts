import java.io.File

// 루트의 .env를 읽어 실행 태스크(run, bootRun)에 환경 변수로 넘긴다. 키는 코드에 두지 않는다.
fun loadDotEnv(): Map<String, String> {
    val file = rootProject.file(".env")
    if (!file.exists()) return emptyMap()
    return file.readLines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
        .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
        .filterValues { it.isNotEmpty() }
}

subprojects {
    apply(plugin = "java")

    repositories {
        mavenCentral()
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(21)
        }
    }

    tasks.withType<JavaExec>().configureEach {
        environment(loadDotEnv())
    }
}
