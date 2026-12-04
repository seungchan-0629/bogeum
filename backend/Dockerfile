FROM eclipse-temurin:17-jre
WORKDIR /app
# bootJar 결과물만 담는다 (-plain.jar 는 실행 불가라 제외됨)
COPY build/libs/*-SNAPSHOT.jar app.jar
ENTRYPOINT ["java", "-Xms256m", "-Xmx768m", "-jar", "app.jar"]
