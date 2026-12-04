FROM eclipse-temurin:17-jdk
WORKDIR /app
COPY src ./src
COPY static ./static
RUN mkdir -p out data && javac -d out src/*.java
ENV DATA_DIR=/app/data
ENV HOST=0.0.0.0
CMD ["java", "-cp", "out", "ShuttleServer"]
