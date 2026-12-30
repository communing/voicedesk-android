# Baukasten der VoiceDesk-App
FROM eclipse-temurin:21-jdk
RUN apt-get update -qq && apt-get install -y -qq unzip curl python3 >/dev/null && rm -rf /var/lib/apt/lists/*
ENV ANDROID_HOME=/opt/android ANDROID_USER_HOME=/cache/android GRADLE_USER_HOME=/cache/gradle
RUN mkdir -p $ANDROID_HOME/cmdline-tools && curl -sfo /tmp/t.zip https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip && unzip -q /tmp/t.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest && rm /tmp/t.zip \
 && yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses >/dev/null && $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.2" "build-tools;36.0.0" "platform-tools" >/dev/null
RUN curl -sfLo /tmp/g.zip https://services.gradle.org/distributions/gradle-9.9.4-bin.zip && echo "$(curl -sfL https://services.gradle.org/distributions/gradle-9.9.4-bin.zip.sha256)  /tmp/g.zip" | sha256sum -c && unzip -q /tmp/g.zip -d /opt && rm /tmp/g.zip && ln -s /opt/gradle-9.9.4/bin/gradle /usr/local/bin/gradle
WORKDIR /app
