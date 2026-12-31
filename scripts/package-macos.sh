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
COMMON=(
  --name elastic-panel
  --app-version "$VERSION"
  --dest "$DIST"
  --input "$STAGE"
  --main-jar "elastic-panel-$VERSION.jar"
  --main-class com.elasticpanel.Launcher
  --module-path "$ROOT/target/lib"
  --add-modules "$MODULES"
  --java-options "--enable-native-access=javafx.graphics"
  --icon "$ROOT/packaging/icons/app.icns"
  --vendor elastic-panel
  --description "Elasticsearch desktop client"
  --copyright "Copyright (c) 2026 elastic-panel"
  --mac-package-identifier com.elasticpanel.app
  --mac-package-name elastic-panel
  --mac-app-category public.app-category.developer-tools
)
if [[ -n "${MACOS_SIGN_IDENTITY:-}" ]]; then
  echo "==> 使用 Developer ID 签名"
  COMMON+=(--mac-sign --mac-signing-key-user-name "$MACOS_SIGN_IDENTITY")
  if [[ -n "${MACOS_KEYCHAIN:-}" ]]; then
    COMMON+=(--mac-signing-keychain "$MACOS_KEYCHAIN")
  fi
  ENTITLEMENTS="${MACOS_ENTITLEMENTS:-$ROOT/packaging/macos/entitlements.plist}"
  if [[ -f "$ENTITLEMENTS" ]]; then
    COMMON+=(--mac-entitlements "$ENTITLEMENTS")
  fi
else
  echo "未配置 MACOS_SIGN_IDENTITY，将生成未签名 DMG；Gatekeeper 会拦截未签名应用。"
fi

APP_IMAGE_ARGS=("${COMMON[@]}" --jlink-options "--strip-native-commands --strip-debug --no-man-pages --no-header-files --compress zip-6")

echo "==> 生成便携版 app-image（zip-6）"
"$JPACKAGE" --type app-image "${APP_IMAGE_ARGS[@]}"
echo "==> 生成 DMG"
"$JPACKAGE" --type dmg "${COMMON[@]}"

RAW_DMG="$(ls "$DIST"/elastic-panel-*.dmg 2>/dev/null | head -n 1 || true)"
if [[ -z "$RAW_DMG" ]]; then
  echo "未找到生成的 DMG 文件" >&2
  exit 1
fi

ARCH="$(uname -m)"
case "$ARCH" in
  arm64) ARCH_LABEL=arm64 ;;
  x86_64) ARCH_LABEL=x64 ;;
  *) ARCH_LABEL="$ARCH" ;;
esac
DMG="$DIST/elastic-panel-$VERSION-macos-$ARCH_LABEL.dmg"
mv "$RAW_DMG" "$DMG"

if [[ -n "${MACOS_NOTARY_APPLE_ID:-}" && -n "${MACOS_NOTARY_PASSWORD:-}" && -n "${MACOS_NOTARY_TEAM_ID:-}" ]]; then
  echo "==> 提交 Apple 公证"
  xcrun notarytool submit "$DMG" \
    --apple-id "$MACOS_NOTARY_APPLE_ID" \
    --password "$MACOS_NOTARY_PASSWORD" \
    --team-id "$MACOS_NOTARY_TEAM_ID" \
    --wait
  echo "==> 钉入公证票据"
  xcrun stapler staple "$DMG"
  xcrun stapler validate "$DMG"
else
  echo "未配置 MACOS_NOTARY_APPLE_ID / MACOS_NOTARY_PASSWORD / MACOS_NOTARY_TEAM_ID，跳过公证。"
fi

echo "==> 打包完成"
ls -lh "$DIST"
