// Derive EMC's town grid geometry from the public Dynmap marker files.
//
// Research tool behind the area scan's plot check (D-47, D-51; see ../emc-map-residence-data.md).
// NOT part of the build — the mod ships its output, src/main/resources/emcshopscribe/town-grids.json,
// and this script exists so a future session can re-derive that file rather than trust it.
//
//   node derive-town-grids.js <dir-of-marker-json> > town-grids.json
//
// Run it from cmd rather than PowerShell, whose > adds a byte-order mark to the file.
//
// Input: one marker_town.json per server, named <server>.json, fetched by hand from
//   https://<server>map.emc.gs/tiles/_markers_/marker_town.json
// Those raw files are deliberately NOT committed: ~8 MB carrying 19,000 player names
// paired with their residence coordinates. This script's OUTPUT is the innocuous part —
// street-grid offsets, no players, no addresses.
const fs = require('fs'), path = require('path');
const dir = process.argv[2] || '.';
const SERVERS = ['smp1','smp2','smp3','smp4','smp5','smp6','smp7','smp8','smp9','utopia'];
// A real street line is shared by about 45 plots (31 on utopia). One residence claimed a few blocks
// off the grid must not become a line of its own, or every plot row gains a false strip of street.
const MIN_PLOTS_ON_A_LINE = 5;
const out = { note: 'Derived from EMC public Dynmap marker files. Geometry only: no owners, no addresses.',
              derived: new Date().toISOString().slice(0,10), servers: {} };

function lines(values, server, axis) {
  const counts = {};
  values.forEach(v => { counts[v] = (counts[v] || 0) + 1; });
  const stray = Object.keys(counts).filter(v => counts[v] < MIN_PLOTS_ON_A_LINE);
  if (stray.length) console.error(server + ': ignored stray ' + axis + ' offsets ' + stray.join(','));
  return Object.keys(counts).filter(v => counts[v] >= MIN_PLOTS_ON_A_LINE).map(Number).sort((a, b) => a - b);
}

for (const s of SERVERS) {
  const f = path.join(dir, s + '.json');
  if (!fs.existsSync(f)) { console.error('skip ' + s + ' (no ' + f + ')'); continue; }
  const m = JSON.parse(fs.readFileSync(f, 'utf8').replace(/^﻿/, ''));
  // Main residences only. A subzone's label is "<residence>.<zone>" and sits INSIDE its parent.
  const rs = Object.values(m.sets['empire.residences'].areas)
    .filter(o => !o.label.includes('.'))
    .map(o => ({ x0: Math.min(...o.x), z0: Math.min(...o.z),
                 w: Math.max(...o.x) - Math.min(...o.x), h: Math.max(...o.z) - Math.min(...o.z) }));

  const tally = {};
  rs.forEach(r => { const k = r.w + 'x' + r.h; tally[k] = (tally[k] || 0) + 1; });
  const [modal] = Object.entries(tally).sort((a, b) => b[1] - a[1])[0];
  const [pw, ph] = modal.split('x').map(Number);

  const std = rs.filter(r => r.w === pw && r.h === ph);
  const xs = lines(std.map(r => r.x0), s, 'x');
  const zs = lines(std.map(r => r.z0), s, 'z');

  // A cell is a plot only if it holds one residence, and one that lives inside it. A residence a block
  // bigger or smaller than usual still does; one spanning a street, or two sharing a cell, does not.
  const cellsOf = r => xs.flatMap(x => zs.filter(z => r.x0 < x + pw && x < r.x0 + r.w && r.z0 < z + ph && z < r.z0 + r.h)
    .map(z => x + ',' + z));
  const inCell = {};
  rs.forEach(r => cellsOf(r).forEach(c => { (inCell[c] = inCell[c] || []).push(r); }));
  const notPlots = rs.filter(r => {
    const cells = cellsOf(r);
    return cells.length > 1 || cells.some(c => inCell[c].length > 1);
  });

  out.servers[s] = {
    plot: { w: pw, h: ph },
    xs, zs,
    residences: rs.length,
    // [x, z, width, depth]: rectangles only, no labels. A cell one of these touches is no plot (D-51).
    oddAreas: notPlots.map(r => [r.x0, r.z0, r.w, r.h]).sort((a, b) => a[0] - b[0] || a[1] - b[1])
  };
}
console.log(JSON.stringify(out, null, 1));
