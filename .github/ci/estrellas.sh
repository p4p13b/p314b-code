#!/usr/bin/env bash
# Estrellas del tallercito: lo que el celular sube como estrella va directo
# al sitio, sin pasar por la bandeja del taller. Corre en cada vuelta de
# vigilar.yml, antes de mirar el repo privado:
#
#   1. Pregunta al buzón del sitio si hay estrellas esperando
#      (GET /api/tallercito/estrellas, con el secreto TALLERCITO_CI).
#   2. Si hay, clona el repo privado y escribe cada una como
#      sitio/obras/<slug>.json, categoría «no teología», ya publicada
#      (estrellas.mjs, con las mismas funciones que usa el taller).
#   3. La guarda en main (commit del bot) y le avisa al buzón que ya está
#      (POST /api/tallercito/estrellas/hechas).
#   4. Lanza «Publicar sitio» y «Superficie»: un commit del bot no los lanza
#      solo (vigilar.sh no cuenta los commits del bot).
#
# Si algo falla, no le avisa al buzón: la próxima vuelta reintenta, y la
# estrella que ya quedó escrita no se repite (estrellas.mjs la reconoce por
# «tallercito_id»). En el registro público solo quedan cantidades.
. "$(dirname "$0")/comun.sh"

if [ -z "${TALLERCITO_CI:-}" ]; then
  echo "· estrellas: falta el secreto TALLERCITO_CI, no se mira el buzón"
  exit 0
fi
if [ -z "${P314B_TOKEN:-}" ]; then
  echo "· estrellas: falta el secreto P314B_TOKEN"
  exit 0
fi

BUZON="https://www.p314b.space/api/tallercito"
T="$RUNNER_TEMP/estrellas"
mkdir -p "$T"

if ! curl -fsS --max-time 30 -H "Authorization: Bearer $TALLERCITO_CI" "$BUZON/estrellas" -o "$T/estrellas.json" 2>> "$REGISTRO"; then
  echo "::warning title=Estrellas::No se pudo leer el buzón de estrellas; se reintenta en la próxima vuelta."
  exit 0
fi
n=$(jq '.estrellas | length' "$T/estrellas.json" 2>/dev/null || echo 0)
if [ "${n:-0}" -eq 0 ]; then
  echo "· estrellas: ninguna esperando"
  exit 0
fi
echo "★ estrellas: $n esperando"

callado "clonar el repo privado" git clone -q --depth 1 \
  "https://x-access-token:${P314B_TOKEN}@github.com/$PRIVADO.git" "$REPO_DIR" || exit 1
# jsdom, fijo en una versión, en una carpeta aparte (no es del sitio).
callado "instalar jsdom" npm install --prefix "$T/dep" --no-save --no-audit --no-fund --ignore-scripts jsdom@24.1.3 || exit 1
NODE_PATH="$T/dep/node_modules" callado "escribir las estrellas" \
  node "$CI/estrellas.mjs" "$REPO_DIR" "$T/estrellas.json" "$T/hechas.json" || exit 1

mapfile -t nuevas < <(jq -r '.hechas[] | select(.nueva) | "sitio/obras/" + .slug + ".json"' "$T/hechas.json")
if [ "${#nuevas[@]}" -gt 0 ]; then
  guardar "Tallercito: ${#nuevas[@]} estrella(s) desde el celular" "${nuevas[@]}" || exit 1
fi

jq '{ ids: [.hechas[].id] }' "$T/hechas.json" > "$T/ids.json"
if ! curl -fsS --max-time 30 -X POST -H "Authorization: Bearer $TALLERCITO_CI" -H 'Content-Type: application/json' \
    --data-binary "@$T/ids.json" "$BUZON/estrellas/hechas" -o /dev/null 2>> "$REGISTRO"; then
  echo "::warning title=Estrellas::Quedaron guardadas pero no se pudo avisar al buzón; la próxima vuelta no las repite."
fi

if [ "${#nuevas[@]}" -gt 0 ]; then
  primera=$(jq -r '[.hechas[] | select(.nueva)][0].slug' "$T/hechas.json")
  gh workflow run publicar.yml --ref main -f obra="$primera" > /dev/null && echo "✓ se lanzó «Publicar sitio»"
  gh workflow run superficie.yml --ref main > /dev/null && echo "✓ se lanzó «Superficie»"
fi
echo "✓ estrellas: ${#nuevas[@]} nueva(s) en el sitio"
