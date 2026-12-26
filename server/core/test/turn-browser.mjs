// A real browser through the server in between: node turn-browser.mjs <java> <classpath> <chrome> <address of this computer> <profile folder>
import { spawn } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { createInterface } from 'node:readline';
const [java, cp, chrome, me, profile] = process.argv.slice(2);
const turn = spawn(java, ['-cp', cp, 'TurnTest', 'serve', me], { stdio: ['pipe', 'pipe', 'inherit'] });
const lines = createInterface({ input: turn.stdout })[Symbol.asyncIterator]();
const t = JSON.parse((await lines.next()).value);
const web = spawn(chrome, ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--disable-features=WebRtcHideLocalIpsWithMdns', 'about:blank'], { stdio: 'ignore' });
let failed = 1;
try {
  let port;
  for (let i = 0; i < 80 && !port; i++) { await new Promise((r) => setTimeout(r, 250)); const f = `${profile}/DevToolsActivePort`; if (existsSync(f)) port = readFileSync(f, 'utf8').split('\n')[0]; }
  const page = (await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find((p) => p.type === 'page');
  const ws = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((r) => { ws.onopen = r; });
  const run = (code) => new Promise((r) => { ws.onmessage = (m) => { const d = JSON.parse(m.data); if (d.id) r(d.result.result.value ?? JSON.stringify(d.result)); }; ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: code, awaitPromise: true, returnByValue: true } })); });
  const code = (both) => `(async () => {
    const ice = (u) => [{ urls: 'turn:${me}:${t.port}?transport=udp', username: u[0], credential: u[1] }];
    const a = new RTCPeerConnection({ iceServers: ice(${JSON.stringify(t.one)}), iceTransportPolicy: 'relay' });
    const b = new RTCPeerConnection(${both} ? { iceServers: ice(${JSON.stringify(t.two)}), iceTransportPolicy: 'relay' } : {});
    a.onicecandidate = (e) => e.candidate && b.addIceCandidate(e.candidate); b.onicecandidate = (e) => e.candidate && a.addIceCandidate(e.candidate);
    const c = Object.assign(document.createElement('canvas'), { width: 640, height: 1360 }), g = c.getContext('2d');
    let n = 0; setInterval(() => { g.fillStyle = 'hsl(' + (n * 7 % 360) + ' 80% 50%)'; g.fillRect(0, 0, 640, 1360); g.fillStyle = '#fff'; g.font = '80px sans-serif'; g.fillText(n++, 50, 200); }, 33);
    c.captureStream(30).getTracks().forEach((x) => a.addTrack(x));
    const ch = a.createDataChannel('x'); const start = performance.now();
    b.ondatachannel = (e) => { e.channel.onmessage = (m) => e.channel.send(m.data); };
    await a.setLocalDescription(); await b.setRemoteDescription(a.localDescription); await b.setLocalDescription(); await a.setRemoteDescription(b.localDescription);
    const ok = await Promise.race([new Promise((r) => { ch.onopen = () => r(true); }), new Promise((r) => setTimeout(() => r(false), 12000))]);
    const opened = Math.round(performance.now() - start);
    if (!ok) return JSON.stringify({ ok, a: a.iceConnectionState, b: b.iceConnectionState });
    const times = []; for (let i = 0; i < 20; i++) { const s = performance.now(); ch.send('p'); await new Promise((r) => { ch.onmessage = r; }); times.push(performance.now() - s); }
    await new Promise((r) => setTimeout(r, 4000));
    let frames = 0, kind = ''; const st = await b.getStats(); st.forEach((s) => { if (s.type === 'inbound-rtp') frames = s.framesDecoded; });
    const sa = await a.getStats(); sa.forEach((s) => { if (s.type === 'candidate-pair' && s.nominated) kind = sa.get(s.localCandidateId).candidateType + '>' + sa.get(s.remoteCandidateId).candidateType; });
    a.close(); b.close();
    return JSON.stringify({ ok, opened, frames, there_and_back_ms: +times.sort((x, y) => x - y)[10].toFixed(1), kind });
  })()`;
  failed = 0;
  for (const both of [false, true]) {
    const r = JSON.parse(await run(code(both)));
    const good = r.ok && r.frames > 40 && r.kind.startsWith('relay');
    failed += good ? 0 : 1;
    console.log(good ? 'ok   ' : 'FAIL ', both ? 'both through it:' : 'one side through it:', JSON.stringify(r));
  }
  ws.close();
} finally {
  turn.stdin.write('x\n'); console.log((await lines.next()).value); web.kill(); turn.kill();
}
process.exit(failed ? 1 : 0);
