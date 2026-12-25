// Estrellas del tallercito: escribe cada estrella que llegó al buzón como
// obra del repo privado (sitio/obras/<slug>.json), con la categoría
// «no teología», ya publicada. Lo arma con las mismas funciones que usa el
// taller al incorporar (sitio/tallercito-taller.js, window.Tallercito), así
// la conversión del HTML del celular al del sitio es una sola.
//
//     NODE_PATH=<node_modules con jsdom> node estrellas.mjs <repo> <estrellas.json> <hechas.json>
//
// <estrellas.json> es la respuesta de GET /api/tallercito/estrellas. En
// <hechas.json> deja { hechas: [{ id, slug, nueva }] }: «nueva» es false si
// esa estrella ya estaba escrita de una vuelta anterior (se reconoce por
// «tallercito_id»), para no publicarla dos veces.
//
// Solo imprime cantidades: el registro de Actions del repo público lo puede
// leer cualquiera.
import { readFileSync, writeFileSync, readdirSync, existsSync } from 'node:fs';
import { createRequire } from 'node:module';
import path from 'node:path';

const [repo, entrada, salida] = process.argv.slice(2);
if (!repo || !entrada || !salida) { console.error('uso: estrellas.mjs <repo> <estrellas.json> <hechas.json>'); process.exit(2); }

const require = createRequire(import.meta.url);
const { JSDOM, VirtualConsole } = require('jsdom');

const OBRAS = path.join(repo, 'sitio', 'obras');
const script = readFileSync(path.join(repo, 'sitio', 'tallercito-taller.js'), 'utf8');

// Un navegador mínimo, sin red: solo hacen falta las funciones de armado.
const vc = new VirtualConsole();
const dom = new JSDOM('<!DOCTYPE html><body></body>', { url: 'https://www.p314b.space/uploader-v1.html', runScripts: 'outside-only', virtualConsole: vc });
const w = dom.window;
w.fetch = () => Promise.reject(new Error('sin red'));
w.P314B = { modo: 'ci', leerArchivo: async () => { throw new Error('sin archivos'); }, escribirArchivo: async () => {}, marcarPublicar: () => {} };
w.eval(script);
const T = w.Tallercito;
if (!T || typeof T.obraEstrella !== 'function') { console.error('tallercito-taller.js no trae obraEstrella'); process.exit(1); }

// Qué subidas ya están escritas (por si una vuelta anterior guardó y no
// llegó a avisarle al buzón).
const ya = new Map();
for (const f of readdirSync(OBRAS)) {
  if (!f.endsWith('.json')) continue;
  const t = readFileSync(path.join(OBRAS, f), 'utf8');
  if (!t.includes('"tallercito_id"')) continue;
  try { const o = JSON.parse(t); if (o.tallercito_id) ya.set(o.tallercito_id, f.slice(0, -5)); } catch (e) { /* no es nuestra */ }
}

const { estrellas = [] } = JSON.parse(readFileSync(entrada, 'utf8'));
const hechas = [];
for (const e0 of estrellas) {
  if (!e0 || !/^[a-z0-9-]{4,40}$/.test(String(e0.id || '')) || !Array.isArray(e0.partes) || !e0.partes.length) continue;
  if (ya.has(e0.id)) { hechas.push({ id: e0.id, slug: ya.get(e0.id), nueva: false }); continue; }
  // Los objetos pasan al navegador como JSON, para que sean de ese mundo.
  const e = w.JSON.parse(JSON.stringify({ ...e0, estrella: true }));
  const base = T.hacerSlug(e.titulo || '(sin título)') || 'estrella';
  let slug = base, k = 2;
  while (existsSync(path.join(OBRAS, slug + '.json'))) slug = base + '-' + (k++);
  const obra = JSON.parse(w.JSON.stringify(T.obraEstrella(e, slug)));
  writeFileSync(path.join(OBRAS, slug + '.json'), JSON.stringify(obra, null, 2) + '\n');
  ya.set(e.id, slug);
  hechas.push({ id: e.id, slug, nueva: true });
}

writeFileSync(salida, JSON.stringify({ hechas }));
const nuevas = hechas.filter(h => h.nueva).length;
console.log(`estrellas: ${estrellas.length} en el buzón, ${nuevas} escrita(s), ${hechas.length - nuevas} ya estaban`);
