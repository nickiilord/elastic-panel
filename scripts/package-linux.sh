#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="$(sed -n 's:.*<version>\([^<]*\)</version>.*:\1:p' "$ROOT/pom.xml" | head -n 1)"
if [[ -z "$VERSION" ]]; then
  echo "无法从 pom.xml 读取项目版本号" >&2
  exit 1
fi

if [[ -x "$ROOT/.tools/jdk/jdk-27.0.1.1+4/bin/jpackage" ]]; then
  JAVA_HOME="$ROOT/.tools/jdk/jdk-27.0.1.1+4"
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
  JPACKAGE="$JAVA_HOME/bin/jpackage"
elif [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/jpackage" ]]; then
  JPACKAGE="$JAVA_HOME/bin/jpackage"
else
  JAVA_HOME="$ROOT/.tools/jdk/jdk-27.0.1.1+4"
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
  JPACKAGE="$JAVA_HOME/bin/jpackage"
fi
if [[ ! -x "$JPACKAGE" ]]; then
  echo "未找到 jpackage：$JPACKAGE。请安装 JDK 27 并设置 JAVA_HOME。" >&2
  exit 1
fi

if [[ -x "$ROOT/.tools/apache-maven-3.9.16/bin/mvn" ]]; then
  MVN="$ROOT/.tools/apache-maven-3.9.16/bin/mvn"
else
  MVN="mvn"
fi

echo "==> Maven 构建"
"$MVN" -B -ntp clean package

STAGE="$ROOT/target/package-input"
DIST="$ROOT/dist"
rm -rf "$STAGE" "$DIST"
mkdir -p "$STAGE" "$DIST"
cp "$ROOT/target/elastic-panel-$VERSION.jar" "$STAGE/"
find "$ROOT/target/lib" -name '*.jar' ! -name 'javafx-*' -exec cp {} "$STAGE/" \;

MODULES="javafx.controls,java.sql,java.net.http"
BASE=(
  --name elastic-panel
  --app-version "$VERSION"
  --dest "$DIST"
  --input "$STAGE"
  --main-jar "elastic-panel-$VERSION.jar"
  --main-class com.elasticpanel.Launcher
  --module-path "$ROOT/target/lib"
  --add-modules "$MODULES"
  --java-options "--enable-native-access=javafx.graphics"
  --icon "$ROOT/packaging/icons/app.png"
  --vendor elastic-panel
  --description "Elasticsearch desktop client"
  --copyright "Copyright (c) 2026 elastic-panel"
)
COMMON=("${BASE[@]}"
  --linux-package-name elastic-panel
  --linux-menu-group "Development"
  --linux-shortcut
)
APP_IMAGE_ARGS=("${BASE[@]}" --jlink-options "--strip-native-commands --strip-debug --no-man-pages --no-header-files --compress zip-6")

DEB_DEPS="${LINUX_DEB_DEPS:-libgtk-3-0,libx11-6,libxext6,libxrender1,libxtst6,libxi6,libxxf86vm1,libfreetype6}"
RPM_DEPS="${LINUX_RPM_DEPS:-gtk3,libX11,libXext,libXrender,libXtst,libXi,libXxf86vm,freetype}"
MAINTAINER="${LINUX_MAINTAINER:-elastic-panel@users.noreply.github.com}"

echo "==> 生成便携版 app-image（zip-6）"
"$JPACKAGE" --type app-image "${APP_IMAGE_ARGS[@]}"
echo "==> 生成 DEB"
DEB_ARGS=("${COMMON[@]}" --linux-deb-maintainer "$MAINTAINER")
if [[ -n "$DEB_DEPS" ]]; then
  DEB_ARGS+=(--linux-package-deps "$DEB_DEPS")
fi
"$JPACKAGE" --type deb "${DEB_ARGS[@]}"

echo "==> 生成 RPM"
RPM_ARGS=("${COMMON[@]}" --linux-rpm-license-type "${LINUX_RPM_LICENSE:-Proprietary}" --linux-app-release "${LINUX_APP_RELEASE:-1}" --linux-app-category "Development")
if [[ -n "$RPM_DEPS" ]]; then
  RPM_ARGS+=(--linux-package-deps "$RPM_DEPS")
fi
"$JPACKAGE" --type rpm "${RPM_ARGS[@]}"

echo "==> 打包完成"
ls -lh "$DIST"
