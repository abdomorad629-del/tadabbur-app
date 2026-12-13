// بيجهّز صفحات المصحف (604 صفحة + الخطوط) ويحطها جوه assets عشان تتدمج في الـAPK.
// بيشتغل أوتوماتيك في GitHub Actions. اللي موجود فعلًا بيتخطاه.
import fs from 'node:fs/promises';
import path from 'node:path';

const OUT = process.env.OUT || 'app/src/main/assets/pages';
const FROM = +(process.env.FROM || 1), TO = +(process.env.TO || 604);
const API = 'https://api.alquran.cloud/v1';
const sleep = ms => new Promise(r => setTimeout(r, ms));
const exists = p => fs.access(p).then(() => true, () => false);

async function get(u, type = 'json', t = 0) {
  try {
    const r = await fetch(u);
    if (!r.ok) throw new Error(r.status + ' ' + u);
    return type === 'json' ? await r.json() : Buffer.from(await r.arrayBuffer());
  } catch (e) {
    if (t < 6) { await sleep(1500 * (t + 1)); return get(u, type, t + 1); }
    throw e;
  }
}
async function pool(items, n, fn) {
  let i = 0;
  await Promise.all(Array.from({ length: n }, async () => { while (i < items.length) await fn(items[i++]); }));
}

await fs.mkdir(path.join(OUT, 'fonts'), { recursive: true });
const failed = [];

// surahs.json
const sf = path.join(OUT, 'surahs.json');
let surahs;
if (await exists(sf)) surahs = JSON.parse(await fs.readFile(sf, 'utf8'));
else { surahs = (await get(API + '/surah')).data; await fs.writeFile(sf, JSON.stringify(surahs)); }
const cum = [0]; surahs.forEach(s => cum.push(cum[cum.length - 1] + s.numberOfAyahs));
const surahOf = g => { let s = 1; while (s < 114 && cum[s] < g) s++; return s; };
const juzOf = n => Math.max(1, Math.min(30, Math.floor((n - 2) / 20) + 1));

// qsimple.json (للبحث)
const qf = path.join(OUT, 'qsimple.json');
if (!(await exists(qf))) {
  const d = (await get(API + '/quran/quran-simple')).data.surahs.map(z => z.ayahs.map(a => [a.numberInSurah, a.text]));
  await fs.writeFile(qf, JSON.stringify(d));
}

const nums = Array.from({ length: TO - FROM + 1 }, (_, i) => FROM + i);
let done = 0;
await pool(nums, 4, async n => {
  try {
    const pf = path.join(OUT, `p${n}.json`);
    if (!(await exists(pf))) {
      const d = (await get(`${API}/page/${n}/quran-uthmani`)).data;
      const t = d.ayahs.map(a => [a.number, a.surah && a.surah.number ? a.surah.number : surahOf(a.number), a.numberInSurah, a.juz || juzOf(n), a.text]);
      const q = await get(`https://api.quran.com/api/v4/verses/by_page/${n}?words=true&word_fields=text_uthmani,code_v1,line_number&per_page=50`);
      const rows = {};
      q.verses.forEach(v => {
        const [s, a] = v.verse_key.split(':').map(Number);
        v.words.forEach(w => (rows[w.line_number] = rows[w.line_number] || []).push([s, a, w.position, w.char_type_name === 'end' ? 1 : 0, w.text_uthmani || w.text, w.code_v1 || '']));
      });
      const l = Object.keys(rows).map(Number).sort((x, y) => x - y).map(k => rows[k]);
      if (!t.length || !l.length) throw new Error('empty page ' + n);
      await fs.writeFile(pf, JSON.stringify({ t, l }));
    }
    const ff = path.join(OUT, 'fonts', `p${n}.woff2`);
    if (!(await exists(ff))) await fs.writeFile(ff, await get(`https://verses.quran.com/fonts/quran/hafs/v1/woff2/p${n}.woff2`, 'buf'));
  } catch (e) { failed.push(n + ': ' + e.message); }
  if (++done % 50 === 0) console.log(`pages ${done}/${nums.length}`);
});

if (failed.length) { console.error('FAILED:\n' + failed.join('\n')); process.exit(1); }
console.log('done: ' + nums.length + ' pages');
