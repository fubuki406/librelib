# Linux test image: Ubuntu 24.04 + Temurin JDK 21 + the official ProjectLibre .deb + DejaVu fonts.
# Usage (from the repository root): see docker/linux-test/README.md
FROM eclipse-temurin:21-jdk-noble

ARG PROJECTLIBRE_VERSION=1.9.8

RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl fontconfig fonts-dejavu-core \
      # a virtual display for the GUI check (-PguiCheck): ProjectLibre's real GUI runs under Xvfb
      xvfb xauth libxtst6 libxi6 libxrender1 \
 && curl -fsSL --retry 3 -o /tmp/projectlibre.deb \
      "https://sourceforge.net/projects/projectlibre/files/ProjectLibre/${PROJECTLIBRE_VERSION}/projectlibre_${PROJECTLIBRE_VERSION}_amd64.deb/download" \
 # The package's postinst registers a desktop menu entry (xdg-desktop-menu), which fails without
 # these directories; a desktop system has them.
 && mkdir -p /etc/xdg/menus /usr/share/applications /usr/share/desktop-directories \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends /tmp/projectlibre.deb \
 && dpkg -L projectlibre > /opt/projectlibre-files.txt \
 && rm -rf /tmp/projectlibre.deb /var/lib/apt/lists/*

COPY run-tests.sh /usr/local/bin/run-tests.sh
RUN chmod +x /usr/local/bin/run-tests.sh

# Gradle caches live in a volume so repeated runs do not re-download dependencies.
ENV GRADLE_USER_HOME=/gradle-home
WORKDIR /work
ENTRYPOINT ["/usr/local/bin/run-tests.sh"]
