// A pretend Onefinity controller for README screenshots: made-up data only, no machine needed.
// Serves the live state feed (ws://host/websocket) and the /api endpoints the apps read.
// Anything the apps send (G-code, jog, PUTs) is ignored, so nothing can move.
//
// Usage: node fake-controller.js [port]      (default 8080; no npm packages needed)
// Then:  .\gradlew.bat -p desktop snapshot "-PsnapArgs=<outdir> 1920 1080 1 Toolpath" -Psnaphost=127.0.0.1:8080
// The fixtures follow the firmware repo's tools/screenshots/shoot.js, so both sets of screenshots match.
const http = require('http');
const crypto = require('crypto');

const PORT = Number(process.argv[2] || 8080);
const now = Date.now() / 1000;
const DAY = 86400;
const FILE = 'Walnut serving tray - pocket and profile.ngc';
const PROGRAM_TIME = 3125; // s

// ---------------------------------------------------------------- toolpath (same as the firmware screenshots)
function toolpath() {
  const pts = [];
  const push = (x, y, z) => pts.push(x, y, z);
  push(0, 0, 10);
  for (const z of [-3, -6]) {
    for (let i = 0; i < 9; i++) {
      const x0 = 60 + i * 9, y0 = 40 + i * 9, x1 = 340 - i * 9, y1 = 200 - i * 9;
      if (x1 <= x0 || y1 <= y0) break;
      push(x0, y0, i ? z : 5); push(x0, y0, z); push(x1, y0, z); push(x1, y1, z); push(x0, y1, z); push(x0, y0, z);
    }
    push(60, 40, 5);
  }
  for (const z of [-6, -12, -18]) {
    for (let a = 0; a <= 64; a++) {
      const t = (a / 64) * Math.PI * 2;
      const c = Math.cos(t), s = Math.sin(t);
      push(200 + 175 * Math.sign(c) * Math.pow(Math.abs(c), 0.35), 120 + 105 * Math.sign(s) * Math.pow(Math.abs(s), 0.35), z);
    }
  }
  push(25, 120, 10);
  return new Float32Array(pts);
}
const POSITIONS = toolpath();
const SPEEDS = new Float32Array(POSITIONS.length / 3).fill(2000);
SPEEDS[0] = NaN; // first move is a rapid

const PROGRAM = [
  '(Walnut serving tray - pocket and profile)',
  '(T1 D=6.35 - 1/4in downcut end mill)',
  'G21 G90',
  'T1 M6 (1/4in downcut end mill)',
  'S18000 M3',
  'G0 X0 Y0 Z10',
  'M30',
].join('\n') + '\n';

// ---------------------------------------------------------------- controller data
const files = [
  FILE,
  'Cutting board - juice groove.nc',
  'Shop sign - V-carve.ngc',
  'Drawer fronts - 4 up.nc',
  'Surfacing 1in bit.nc',
  'Box joint jig.gcode',
  'Coaster outline - set of 6.nc',
];
const macros = [
  { name: 'Park rear', file_name: 'park-rear.nc', color: '#dedede' },
  { name: 'Surfacing', file_name: 'Surfacing 1in bit.nc', color: '#2e7d32' },
];

// A job about 40% done, all axes homed, work origin set so the program fits the travel.
const offset = { x: 100, y: 120, z: -60 };
const state = {
  xx: 'RUNNING', cycle: 'running', metric: true,
  xp: offset.x + 268.4, yp: offset.y + 61.3, zp: offset.z - 6,
  offset_x: offset.x, offset_y: offset.y, offset_z: offset.z,
  '0homed': 1, '1homed': 1, '2homed': 1, '3homed': 1,
  '0tn': 0, '0tm': 816, '1tn': 0, '1tm': 816, '2tn': 0, '2tm': 816, '3tn': -133, '3tm': 0,
  '0df': 0, '1df': 0, '2df': 0, '3df': 0, power_shutdown: false,
  selected: FILE, selected_time: now - 3 * 3600, plan_time: Math.round(PROGRAM_TIME * 0.4),
  line: 1840, tool: 1, feed: 2000, speed: 18000, pr: '', pw: 1,
  files, macros, macros_list: macros.map(m => ({ file_name: m.file_name })),
  messages: [], maint_due: 0,
};

const config = {
  settings: { units: 'METRIC', 'probing-prompts': true },
  motors: [
    { axis: 'X', enabled: true, 'max-velocity': 10 }, { axis: 'Y', enabled: true, 'max-velocity': 10 },
    { axis: 'Y', enabled: true, 'max-velocity': 10 }, { axis: 'Z', enabled: true, 'max-velocity': 3 },
  ],
  probe: { 'probe-zdim': 15.4, 'probe-fast-seek': 75, 'probe-slow-seek': 25 },
  macros, non_macros_list: files.map(f => ({ file_name: f })),
  gcode_list: [{ name: 'default', type: 'folder', files: files.map(f => ({ file_name: f })) }],
  version: '1.6.6', full_version: '1.6.6',
};

const jobs = [
  [FILE, 'job', 2 * 3600, 2412, 'finished'],
  ['Cutting board - juice groove.nc', 'job', DAY + 2000, 2950, 'finished'],
  ['Shop sign - V-carve.ngc', 'job', 2 * DAY, 812, 'stopped'],
  ['Shop sign - V-carve.ngc', 'job', 2 * DAY + 3000, 3720, 'finished'],
  ['Drawer fronts - 4 up.nc', 'job', 4 * DAY, 1980, 'finished'],
  ['Box joint jig.gcode', 'job', 6 * DAY, 1450, 'estop'],
  ['Coaster outline - set of 6.nc', 'job', 8 * DAY, 1220, 'finished'],
].map(([file, kind, ago, run, outcome], i) => ({
  id: 20 - i, file, kind, start: now - ago, end: now - ago + run + 60, run_time: run, paused: 60,
  estimate: run * 1.04, outcome, line: 0,
}));

function maintenance() {
  const t = (id, name, counter, hours, days, used, since) => {
    const parts = []; if (hours) parts.push(used / hours); if (days) parts.push(since / days);
    const progress = Math.max(...parts);
    return { id, name, counter, hours, days, used_hours: used, days_since: since, progress, due: progress >= 1,
      enabled: true, snoozed: false, alert: progress >= 1, snooze_until: null, builtin: null, base: 0,
      last_done: now - since * DAY, sort: id };
  };
  const tasks = [
    t(1, 'Wipe down the rails and ball screws, vacuum the dust', 'motion', 10, 7, 6.1, 4),
    t(2, 'Lubricate the ball screws and linear rails', 'motion', 40, 30, 22.4, 19),
    t(3, 'Check coupler set screws, frame bolts and the cable chain', 'motion', null, 30, 0, 12),
    t(4, 'Check the router brushes', 'router', 100, null, 41.3, 60),
    t(5, 'Clean the controller fan and vents', 'motion', null, 91, 0, 33),
  ];
  return { counters: { motion: 128.4, router: 96.7, jobs: 61 }, tasks, due: tasks.filter(x => x.alert).length,
    log: [{ id: 3, task_id: 1, name: tasks[0].name, time: now - 4 * DAY, action: 'done', note: null }],
    snooze_days: [1, 3, 7] };
}

// ---------------------------------------------------------------- HTTP
const server = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  const p = decodeURIComponent(url.pathname);
  const json = (body, status = 200) => { res.writeHead(status, { 'Content-Type': 'application/json' }); res.end(JSON.stringify(body)); };
  const bin = arr => { res.writeHead(200, { 'Content-Type': 'application/octet-stream' }); res.end(Buffer.from(arr.buffer)); };
  console.log(req.method, p);
  if (req.method !== 'GET') { req.resume(); return json('ok'); } // every command is accepted and ignored
  if (!p.startsWith('/api/')) return json('not found', 404);
  const a = p.slice(5);
  if (a === 'config/load') return json(config);
  if (a.startsWith('path/')) {
    if (a.endsWith('/positions')) return bin(POSITIONS);
    if (a.endsWith('/speeds')) return bin(SPEEDS);
    return json({ progress: 1, time: PROGRAM_TIME, lines: 18452, maxSpeed: 2000,
      bounds: { min: { x: 25, y: 15, z: -18 }, max: { x: 375, y: 225, z: 10 } } });
  }
  if (a.startsWith('file/')) { res.writeHead(200, { 'Content-Type': 'text/plain' }); return res.end(PROGRAM); }
  if (a.startsWith('history')) {
    const totals = { week: { jobs: 6, time: 13734 }, month: { jobs: 23, time: 52010 }, all: { jobs: 61, time: 348120 } };
    return json({ total: jobs.length, jobs, totals });
  }
  if (a === 'maintenance') return json(maintenance());
  return json('not found', 404); // e.g. /api/video: no camera in screenshots
});

// ---------------------------------------------------------------- websocket (minimal, text frames only)
function frame(text) {
  const data = Buffer.from(text);
  const n = data.length;
  const head = n < 126 ? Buffer.from([0x81, n])
    : n < 65536 ? Buffer.from([0x81, 126, n >> 8, n & 255])
    : (() => { const b = Buffer.alloc(10); b[0] = 0x81; b[1] = 127; b.writeBigUInt64BE(BigInt(n), 2); return b; })();
  return Buffer.concat([head, data]);
}

server.on('upgrade', (req, socket) => {
  if (!req.url.startsWith('/websocket')) return socket.destroy();
  const accept = crypto.createHash('sha1').update(req.headers['sec-websocket-key'] + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64');
  socket.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n' +
    `Sec-WebSocket-Accept: ${accept}\r\n\r\n`);
  socket.write(frame(JSON.stringify(state)));
  console.log('websocket: sent state');
  socket.on('data', buf => {
    const op = buf[0] & 0x0f;
    if (op === 0x8) return socket.end(Buffer.from([0x88, 0]));
    if (op === 0x9) { // ping -> pong with the same payload
      let len = buf[1] & 0x7f, off = 2; const mask = buf.slice(off, off + 4); off += 4;
      const payload = Buffer.from(buf.slice(off, off + len).map((b, i) => b ^ mask[i % 4]));
      socket.write(Buffer.concat([Buffer.from([0x8a, payload.length]), payload]));
    }
    // text frames (MDI G-code from the apps) are ignored
  });
  socket.on('error', () => {});
});

server.listen(PORT, () => console.log(`fake controller on http://127.0.0.1:${PORT} (made-up data)`));
