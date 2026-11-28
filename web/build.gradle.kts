plugins {
    id("org.springframework.boot") version "4.1.2"
    id("io.spring.dependency-management") version "1.1.7"
}

dependencies {
    implementation(project(":core"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("com.google.zxing:core:3.5.3") // 주보용 QR
}

// 받은 파일·카드 저장소(data/)가 web 폴더 기준이 되도록
tasks.named<JavaExec>("bootRun") {
    workingDir = projectDir
}

dependencies {
    testImplementation("org.springframework.boot:spring-boot-starter-test")
}

tasks.test {
    useJUnitPlatform()
}
