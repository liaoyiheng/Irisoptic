// Run with TEMP and TMP pointing to the exclusive directory containing cold.exe.
// All addresses and ports are local. Only the sender receives the bencoded info.
'use strict'
const fs = require('node:fs')
const path = require('node:path')
const cp = require('node:child_process')
const crypto = require('node:crypto')
const dgram = require('node:dgram')
const http = require('node:http')
const { once } = require('node:events')
const assert = require('node:assert/strict')

const loop = [127, 0, 0, 1].join('.')
const root = path.resolve(process.env.TEMP)
const sha = b => crypto.createHash('sha1').update(b).digest()
const cat = (...args) => Buffer.concat(args.map(b => Buffer.isBuffer(b) ? b : Buffer.from(String(b))))
const endpoint = port => Buffer.from([127, 0, 0, 1, port >> 8, port & 255])

function encode(v) {
    if (typeof v === 'number') return cat('i', v, 'e')
    if (typeof v === 'string' || Buffer.isBuffer(v)) return cat(v.length, ':', v)
    if (Array.isArray(v)) return cat('l', ...v.map(encode), 'e')
    return cat('d', ...Object.keys(v).sort().flatMap(k => [encode(k), encode(v[k])]), 'e')
}

function decode(buf) {
    let i = 0
    function read(depth = 0) {
        if (depth > 32 || i >= buf.length) throw Error()
        const c = buf[i++]
        if (c === 100 || c === 108) {
            const result = c === 100 ? Object.create(null) : []
            while (buf[i] !== 101) {
                if (c === 100) result[read(depth + 1).toString()] = read(depth + 1)
                else result.push(read(depth + 1))
            }
            i++
            return result
        }
        const j = buf.indexOf(c === 105 ? 101 : 58, i)
        if (j < 0) throw Error()
        const n = Number(buf.subarray(c === 105 ? i : i - 1, j))
        i = j + 1
        if (c === 105) return n
        if (!Number.isSafeInteger(n) || n < 0 || i + n > buf.length) throw Error()
        const data = buf.subarray(i, i + n)
        i += n
        return data
    }
    return read()
}

const active = new Set()
function child(mode, name, port, ms, prepare) {
    const dir = fs.mkdtempSync(path.join(root, 'cold-' + name + '-'))
    if (prepare) prepare(dir)
    const args = [mode, path.basename(dir), String(port), String(ms)]
    const p = cp.spawn(path.join(root, 'cold.exe'), args, { cwd: root, windowsHide: true })
    active.add(p)
    p.stderr.resume()
    const timer = setTimeout(() => p.kill(), ms + 45000)
    p.on('close', () => { active.delete(p); clearTimeout(timer) })
    return { p, dir }
}

async function startSeed(isPrivate) {
    const info = encode({
        name: 'media', files: ['a.mkv', 'b.mkv'].map(name => ({ length: 8192, path: [name] })),
        'piece length': 16384, pieces: sha(Buffer.alloc(16384, 120)), ...(isPrivate ? { private: 1 } : {})
    })
    const { p } = child('seed', 'sender', 0, 180000)
    p.stdin.write(cat(info, '\n'))
    const [port] = await Promise.race([once(p.stdout, 'data'), once(p, 'exit').then(() => { throw Error() })])
    assert(Number(port) > 0 && Number(port) <= 65535)
    return { p, port: Number(port), hash: sha(info) }
}

async function routers(seed, state) {
    const sockets = []
    for (let i = 0; i < 2; i++) {
        const sock = dgram.createSocket('udp4')
        sockets.push(sock)
        sock.bind(0, loop)
        await once(sock, 'listening')
        sock.on('message', (packet, remote) => {
            if (remote.address !== loop || state.drop) return
            try {
                const msg = decode(packet)
                if (String(msg.y) !== 'q') return
                const query = String(msg.q)
                const reply = { id: sha('node-' + i) }
                if (query === 'get_peers' && msg.a.info_hash.equals(seed.hash)) {
                    state.targets++
                    reply.values = state.noPeers ? [] : [endpoint(seed.port)]
                    reply.token = 'abc'
                } else if (query === 'get_peers' || query === 'find_node') {
                    reply.nodes = i ? Buffer.alloc(0) : cat(sha('node-1'), endpoint(sockets[1].address().port))
                }
                sock.send(encode({ r: reply, t: msg.t, y: 'r' }), remote.port, loop)
            } catch { state.bad++ }
        })
    }
    return sockets
}

async function exercise(isPrivate) {
    const seed = await startSeed(isPrivate)
    const state = {}
    const sockets = await routers(seed, state)
    const bootstrap = sockets[0].address().port
    const tracker = http.createServer((req, res) => {
        if (req.url.startsWith('/announce?pool=')) {
            state.pool++
            // Keep DHT-only cases independent of the injected tracker.
            res.end(encode({ interval: 1200, peers: Buffer.alloc(0) }))
            return
        }
        else if (req.url.startsWith('/announce')) state.original++
        res.end(encode({ interval: 1200, peers: endpoint(seed.port) }))
    })
    tracker.listen(0, loop)
    await once(tracker, 'listening')
    const url = 'http://' + loop + ':' + tracker.address().port
    const xt = 'magnet:?xt=urn:btih:' + seed.hash.toString('hex')
    const tr = '&tr=' + encodeURIComponent(url + '/announce')
    async function run(name, wait, retry, success, before) {
        Object.assign(state, { drop: name === 'unreachable', noPeers: name === 'no-peers',
            bad: 0, targets: 0, pool: 0, original: 0 })
        const mode = ['cancel', 'disabled'].includes(name) ? name : 'local'
        const { p, dir } = child(mode, name, bootstrap, wait, before)
        const chunks = []
        p.stdout.on('data', b => chunks.push(b))
        p.stdin.end(xt + (name === 'tr' ? tr : '') + '\n' + url + '/announce?pool=1\n')
        const [rc] = await once(p, 'close')
        const text = Buffer.concat(chunks).toString().trim()
        assert.match(text, /^version=[0-9.]+( [a-zA-Z_]+=-?\d+)*$/)
        console.log(isPrivate ? 'private' : name, text, JSON.stringify(state))
        const m = Object.fromEntries(text.split(' ').map(x => x.split('=')))
        assert.equal(rc, 0)
        assert.equal(Number(m.retry || 0), retry)
        assert.equal(Number(m.rc), success ? 0 : 1)
        assert.equal(Number(m.original), Number(name === 'tr'))
        assert.equal(Number(m.payload), 0)
        assert.equal(state.bad, 0)
        if (name !== 'cancel') assert(state.pool > 0)
        if (name === 'cancel') assert.equal(m.timeout, '0')
        if (isPrivate) {
            // The seed knows it is private. Libtorrent deliberately omits
            // ut_metadata, so the magnet stays unknown on the receiver.
            assert(m.ready && m.tracker_peers)
            assert(!m.meta_request && !m.meta_data && !m.verified && !state.targets)
        }
        if (name === 'invalid') assert.equal(m.state_errors, '1')
        if (name === 'restore') assert(Number(m.loaded_nodes) > 0)
        if (success || name === 'no-peers') assert(Number(m.route_updates) >= 2)
        if (success) {
            assert.equal(m.files, '2')
            assert.equal(m.mkv, '2')
            assert.equal(m.verified, '1')
            assert(m.ready && m.meta_request && m.meta_data)
            assert(name === 'tr' ? state.original > 0 : state.targets > 0)
        }
        return dir
    }
    try {
        if (isPrivate) return await run('tr', 2400, 0, false)
        const source = await run('xt', 8000, 1, true)
        const stateFile = 'torrent_dht_state.bin'
        await run('restore', 8000, 1, true, dir =>
            fs.copyFileSync(path.join(source, stateFile), path.join(dir, stateFile)))
        await run('invalid', 8000, 1, true, dir => fs.writeFileSync(path.join(dir, stateFile), 'invalid'))
        await run('tr', 8000, 0, true)
        await run('unreachable', 2700, 0, false)
        await run('no-peers', 10400, 2, false)
        await run('cancel', 300, 0, false)
        await run('disabled', 1700, 0, false)
    } finally {
        seed.p.stdin.end('q')
        for (const sock of sockets) sock.close()
        tracker.close()
        const [rc] = await once(seed.p, 'exit')
        assert.equal(rc, 0)
    }
}

exercise(false).then(() => exercise(true)).catch(() => {
    for (const child of active) child.kill()
    console.error('cold-start assertion failed')
    process.exit(1)
})

