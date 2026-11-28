plugins {
    application
}

dependencies {
    implementation(project(":core"))
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")
}

application {
    mainClass = "app.rema.validation.GenerateCard"
}

// 상대 경로(samples/, output/)가 validation 폴더 기준이 되도록
tasks.named<JavaExec>("run") {
    workingDir = projectDir
}

// 성경 본문 바로잡기 측정 (MeasureVerseCorrection). 예: ./gradlew -q :validation:measure --args="--cards measure/cards-public.json"
tasks.register<JavaExec>("measure") {
    workingDir = projectDir
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "app.rema.validation.MeasureVerseCorrection"
}
