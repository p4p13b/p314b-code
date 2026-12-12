// Pruebas de estrellas.mjs: arma un repo de prueba con el
// tallercito-taller.js del repo privado y una obra que ya existe, y corre el
// script como lo corre el CI.
//
//     P314B=<carpeta del repo privado> NODE_PATH=<node_modules con jsdom> node --test .github/ci/estrellas.test.mjs
//
// Sin P314B o sin jsdom, se saltean y lo dicen.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, copyFileSync, writeFileSync, readFileSync, readdirSync, existsSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import os from 'node:os';
import path from 'node:path';

const AQUI = path.dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
let jsdom = true;
try { require.resolve('jsdom'); } catch (e) { jsdom = false; }
const PRIV = process.env.P314B;
const SIN = !PRIV ? 'falta P314B=<repo privado>' : !jsdom ? 'falta jsdom (NODE_PATH)' : false;

function repoDePrueba() {
  const r = mkdtempSync(path.join(os.tmpdir(), 'estrellas-'));
  mkdirSync(path.join(r, 'sitio', 'obras'), { recursive: true });
  copyFileSync(path.join(PRIV, 'sitio', 'tallercito-taller.js'), path.join(r, 'sitio', 'tallercito-taller.js'));
  writeFileSync(path.join(r, 'sitio', 'obras', 'eones.json'), JSON.stringify({ book: { title: 'Eones' }, chapters: [] }));
  return r;
}
function correr(repo, estrellas) {
  const ent = path.join(repo, 'e.json'), sal = path.join(repo, 'h.json');
  writeFileSync(ent, JSON.stringify({ estrellas }));
  const out = execFileSync(process.execPath, [path.join(AQUI, 'estrellas.mjs'), repo, ent, sal], { env: process.env }).toString();
  return { out, hechas: JSON.parse(readFileSync(sal, 'utf8')).hechas };
}
const estrella = (extra) => Object.assign({ id: 'mj2k-ab12', titulo: 'Eones', subido: '2026-12-12T03:00:00.000Z', estrella: true,
  partes: [{ titulo: '', html: '<p>Hola <b>cielo</b><script>x()</script></p>' }], destino: { tipo: 'nuevo' } }, extra);

test('escribe la estrella publicada, como no teología, sin pisar una obra que ya existe', { skip: SIN }, () => {
  const repo = repoDePrueba();
  const { out, hechas } = correr(repo, [estrella({ nocturno: true })]);
  assert.deepEqual(hechas, [{ id: 'mj2k-ab12', slug: 'eones-2', nueva: true }]);
  assert.doesNotMatch(out, /Eones|cielo/i, 'el registro público no muestra títulos ni textos');
  const o = JSON.parse(readFileSync(path.join(repo, 'sitio', 'obras', 'eones-2.json'), 'utf8'));
  assert.equal(o.categoria, 'no teología');
  assert.equal(o.nocturno, true);
  assert.equal(o.tallercito_id, 'mj2k-ab12');
  assert.equal(o.chapters[0].estado, 'publicada');
  assert.equal(o.chapters[0].body, '<p>Hola <b>cielo</b>x()</p>', 'misma conversión que el taller: la etiqueta de código se va, su texto queda como texto');
  assert.equal(JSON.parse(readFileSync(path.join(repo, 'sitio', 'obras', 'eones.json'), 'utf8')).chapters.length, 0, 'la obra vieja queda igual');
});

test('una segunda vuelta con la misma estrella no la repite', { skip: SIN }, () => {
  const repo = repoDePrueba();
  correr(repo, [estrella()]);
  const { hechas } = correr(repo, [estrella(), estrella({ id: 'mj2k-cd34', titulo: 'Otra' })]);
  assert.deepEqual(hechas, [{ id: 'mj2k-ab12', slug: 'eones-2', nueva: false }, { id: 'mj2k-cd34', slug: 'otra', nueva: true }]);
  assert.deepEqual(readdirSync(path.join(repo, 'sitio', 'obras')).sort(), ['eones-2.json', 'eones.json', 'otra.json']);
});

test('ignora lo que no tiene forma de estrella', { skip: SIN }, () => {
  const repo = repoDePrueba();
  const { hechas } = correr(repo, [estrella({ id: '../x' }), estrella({ id: 'mj2k-ef56', partes: [] }), null]);
  assert.deepEqual(hechas, []);
  assert.ok(!existsSync(path.join(repo, 'sitio', 'obras', 'eones-2.json')));
});
