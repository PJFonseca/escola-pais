#!/usr/bin/env bash
# Gera o APK assinado, dist/latest.json e (só com --publish) cria o release no GitHub.
# Não altera versões: edita escolapais.version em gradle.properties e versionCode em app/build.gradle.kts antes.
# Uso: tools/release.sh [--publish] [--notes "texto" | --notes-file ficheiro]
set -euo pipefail

REPO="PJFonseca/escola-pais"
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$HOME/Android/jdk/jdk-21.0.12+8}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

PUBLISH=0; NOTES=""; NOTES_FILE=""
while [ $# -gt 0 ]; do
  case "$1" in
    --publish) PUBLISH=1 ;;
    --notes) NOTES="$2"; shift ;;
    --notes-file) NOTES_FILE="$2"; shift ;;
    *) echo "Argumento desconhecido: $1" >&2; exit 2 ;;
  esac
  shift
done

VERSION_NAME=$(sed -n 's/^escolapais\.version=//p' gradle.properties | tr -d '[:space:]')
VERSION_CODE=$(sed -n 's/^[[:space:]]*versionCode[[:space:]]*=[[:space:]]*\([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
[ -n "$VERSION_NAME" ] && [ -n "$VERSION_CODE" ] || { echo "Não consegui ler a versão do projeto." >&2; exit 1; }
[ -f keystore.properties ] || { echo "Falta keystore.properties (o APK ficaria sem assinatura de release)." >&2; exit 1; }

if [ -z "$NOTES" ] && [ -z "$NOTES_FILE" ]; then NOTES="Escola Pais $VERSION_NAME"; fi
[ -z "$NOTES_FILE" ] || NOTES=$(cat "$NOTES_FILE")

echo "Versão $VERSION_NAME (código $VERSION_CODE)"
./gradlew --console=plain :app:assembleRelease

SRC=app/build/outputs/apk/release/app-release.apk
[ -f "$SRC" ] || { echo "APK não encontrado: $SRC" >&2; exit 1; }
rm -rf dist; mkdir -p dist
APK="dist/escola-pais-v$VERSION_NAME.apk"
cp "$SRC" "$APK"
SHA=$(sha256sum "$APK" | cut -d' ' -f1)

URL="https://github.com/$REPO/releases/download/v$VERSION_NAME/escola-pais-v$VERSION_NAME.apk"
python3 - "$VERSION_CODE" "$VERSION_NAME" "$URL" "$SHA" "$NOTES" > dist/latest.json <<'PY'
import json, sys
c, n, u, s, notes = sys.argv[1:6]
print(json.dumps({"version_code": int(c), "version_name": n, "url": u, "sha256": s, "notes": notes}, ensure_ascii=False, indent=2))
PY
printf '%s\n' "$NOTES" > dist/notes.md

echo "APK:  $APK"
echo "SHA256: $SHA"
cat dist/latest.json

if [ "$PUBLISH" -eq 1 ]; then
  gh release create "v$VERSION_NAME" "$APK" dist/latest.json --repo "$REPO" \
    --title "Escola Pais $VERSION_NAME" --notes-file dist/notes.md
else
  echo "(sem --publish: nada foi enviado para o GitHub)"
fi
