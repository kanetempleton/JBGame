/*
    ByteMon browser client (the JBend game, JBGame).

    Talks to the game server over a WebSocket. Every message the client sends
    is wrapped as  game::<length>::<payload>  (see PacketHandler.java); what the
    server sends back is plain text, one message per frame:

        welcome:<id>:<name>          you are logged in
        hereyouare:<x>,<y>,<z>       your position; enter the game screen
        updatepos:<x>,<y>,<z>        your position changed
        fillmap:<slot>;<mapcode>;<2500 tile ids>   one 50x50 map section
        hereisplayer:<id>:<x>,<y>,<z>   another player (-2,-2,-2 = gone)
        playername:<id>:<name>       that player's name
        chat:<name>:<text>           chat (empty name = server notice)
        online:<n>                   players online
        invalidpw | loginfail:<why> | goodbye

    and for ByteMon (see Mons.java and Battle.java on the server):

        species:[...]                the kinds of ByteMon and their moves
        mons:[...]                   the ByteMon you own
        wild:<id>,<species>,<x>,<y>,<busy>;...   wild ByteMon near you, once a second
        busy:<id>:<1|0>              that player is in a battle
        challenge:<id>:<ms>:<name>   a player wants to battle you;  challengeoff
        battle:{...}                 the battle you are in, as you see it
        battlelog:<text>             a line for its log

    The client sends  mon:challenge:<id>, mon:accept, mon:decline,
    mon:choose:<bytemon id>, mon:move:<0-3>, mon:catch and mon:run.
*/

(function () {
    'use strict';

    // ---- configuration, filled in by the server when it serves play.html ----
    var conf = window.JBGAME || {};
    function resolved(v) { return v && v.indexOf('{{') !== 0; }
    var apiBase = new URL(resolved(conf.api) ? conf.api : '../../api/', location.href).href;
    var wsUrl;
    if (resolved(conf.ws))
        wsUrl = new URL(conf.ws, location.href).href.replace(/^http/, 'ws');
    else
        wsUrl = (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.hostname + ':8091/';

    var TILE = 40, VIEW = 15, HALF = 7, SECTION = 50, PANEL_X = 600, W = 840, H = 600;
    var compact = false;            // phones: no side panel; the map fills the screen and the panel's facts float over it
    var FONT = '"Comic Sans MS", "Comic Sans", cursive, sans-serif';
    var canvas = document.getElementById('canvas');
    var ctx = canvas.getContext('2d');
    var chatInput = document.getElementById('chatInput');
    var kbd = document.getElementById('kbd');
    // phones and tablets: tap to type, tap to walk
    var touch = (window.matchMedia && window.matchMedia('(pointer: coarse)').matches) || /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent);
    if (touch) {
        chatInput.placeholder = 'Tap here to chat';
        compact = true;
        W = PANEL_X;
    }

    // ---- sprites ----
    var img = {};
    var toLoad = {
        tiles: '../../sprites/map/standardtiles.png',
        me: '../../sprites/entity/player.png',
        other: '../../sprites/entity/player2.png',
        loginBox: '../../sprites/interface/loginbox.png',
        button: '../../sprites/interface/button_blue.png',
        background: '../../sprites/backgrounds/04.png',
        logout: '../../sprites/interface/logoutbutton.png'
    };
    var loaded = 0, total = Object.keys(toLoad).length;
    Object.keys(toLoad).forEach(function (k) {
        var i = new Image();
        i.onload = i.onerror = function () { loaded++; };
        i.src = toLoad[k];
        img[k] = i;
    });

    // ---- state ----
    var state = 'login';            // 'login' or 'game'
    var ws = null, waiting = false, status = '', sessionUser = null;
    var username = '', password = '', field = 0;
    var me = null;                  // {id, name, x, y, z, dx, dy}; dx,dy is where it is drawn, for smooth movement
    var others = {};                // id -> {name, x, y, z, dx, dy}
    var sections = {};              // mapcode -> 2500 tile ids
    var asked = {};                 // mapcode -> when we asked for it
    var chat = [];                  // [{name, text}]
    var online = 0;
    var held = {};                  // direction -> true while its key is down
    var target = null;              // {x, y, at}: where a click or tap is walking you

    var buttons = {
        play: [230, 300, 140, 50],
        guest: [150, 372, 140, 40],
        register: [310, 372, 140, 40],
        logout: [800, 0, 40, 40]
    };
    if (compact) buttons.logout = [PANEL_X - 34, 0, 34, 34];

    // ---- network ----
    function send(payload) {
        if (ws && ws.readyState === 1)
            ws.send('game::' + payload.length + '::' + payload);
    }

    function connect(user, pass) {
        if (waiting)
            return;
        waiting = true;
        status = 'Connecting...';
        var opened = false, answered = false, sock;
        try {
            sock = ws = new WebSocket(wsUrl);
        } catch (e) {
            waiting = false;
            status = 'Could not connect to the game server.';
            return;
        }
        sock.onopen = function () {
            opened = true;
            status = 'Waiting for server response...';
            send('join:' + user + '&' + pass);
        };
        sock.onmessage = function (e) { answered = true; onMessage(String(e.data)); };
        sock.onclose = function () {
            if (ws !== sock)
                return;
            ws = null;
            var wasPlaying = state === 'game';
            if (wasPlaying)
                leaveGame();
            if (waiting || wasPlaying)
                status = wasPlaying ? 'You have been disconnected.' : (!opened ? 'Could not connect to the game server.' : (!answered ? 'The server closed the connection.' : status));
            waiting = false;
        };
        setTimeout(function () {
            if (ws === sock && waiting && state === 'login') {
                status = 'Connection timed out.';
                waiting = false;
                ws = null;
                sock.close();
            }
        }, 10000);
    }

    function onMessage(m) {
        var i;
        if (m === 'pingfromserver') { ws.send('pong::iamalive'); return; }
        if (monMessage(m)) return;
        if (m === 'invalidpw') { status = 'Wrong username or password.'; waiting = false; return; }
        if (m.indexOf('loginfail:') === 0) {
            var why = m.substring(10);
            if (state === 'game') leaveGame();
            status = why; waiting = false;
            return;
        }
        if (m === 'goodbye') { leaveGame(); status = 'Logged out.'; return; }

        if (m.indexOf('welcome:') === 0) {
            var w = m.split(':');
            me = { id: w[1], name: w.slice(2).join(':'), x: 0, y: 0, z: 0, dx: 0, dy: 0 };
        } else if (m.indexOf('hereyouare:') === 0) {
            var p = m.substring(11).split(',').map(Number);
            if (!me) me = { id: '?', name: username };
            me.x = me.dx = p[0]; me.y = me.dy = p[1]; me.z = p[2];
            state = 'game';
            waiting = false;
            status = '';
            password = '';
            chat = [{ name: '', text: 'Welcome to ByteMon, ' + me.name + '.' }, { name: '', text: touch ? 'Tap where you want to walk.' : 'Arrow keys or WASD to walk, or click where you want to go. Enter to chat.' }];
            canvas.width = W;
            kbd.blur();
            document.body.classList.add('in-game');
            requestSections();
        } else if (m.indexOf('updatepos:') === 0) {
            var q = m.substring(10).split(',').map(Number);
            if (me) { me.x = q[0]; me.y = q[1]; me.z = q[2]; requestSections(); }
        } else if (m.indexOf('fillmap:') === 0) {
            var parts = m.substring(8).split(';');
            var data = parts[2].split(' ');
            if (data.length === SECTION * SECTION) {
                var arr = new Uint8Array(data.length);
                for (i = 0; i < data.length; i++) arr[i] = data[i] | 0;
                sections[parseInt(parts[1], 10)] = arr;
            }
        } else if (m.indexOf('hereisplayer:') === 0) {
            var h = m.split(':');
            var c = h[2].split(',').map(Number);
            if (c[0] === -2) { delete others[h[1]]; return; }
            var o = others[h[1]];
            if (!o) o = others[h[1]] = { name: '', dx: c[0], dy: c[1] };
            if (o.x === undefined || o.x < 0) { o.dx = c[0]; o.dy = c[1]; }
            o.x = c[0]; o.y = c[1]; o.z = c[2];
        } else if (m.indexOf('playername:') === 0) {
            var n = m.split(':');
            if (!others[n[1]]) others[n[1]] = { x: -99, y: -99, dx: -99, dy: -99, z: 0 };
            others[n[1]].name = n.slice(2).join(':');
        } else if (m.indexOf('chat:') === 0) {
            var rest = m.substring(5), colon = rest.indexOf(':');
            chat.push({ name: rest.substring(0, colon), text: rest.substring(colon + 1) });
            if (chat.length > 60) chat.shift();
        } else if (m.indexOf('online:') === 0) {
            online = parseInt(m.substring(7), 10) || 0;
        }
    }

    function leaveGame() {
        state = 'login';
        me = null; others = {}; sections = {}; asked = {}; held = {}; target = null;
        resetMons();
        waiting = false;
        canvas.width = 600;
        document.body.classList.remove('in-game');
        if (ws) { var s = ws; ws = null; try { s.close(); } catch (e) { } }
        whoAmI();
    }

    // ---- map ----
    function mapcode(x, y) { return 100000000 + Math.floor(x / SECTION) * 10000 + Math.floor(y / SECTION); }

    function tileAt(x, y) {
        if (x < 0 || y < 0) return -1;
        var s = sections[mapcode(x, y)];
        return s ? s[(x % SECTION) * SECTION + (y % SECTION)] : -1;
    }

    // Ask for every section the view could reach soon that we don't have yet.
    function requestSections() {
        var now = Date.now();
        for (var ox = -1; ox <= 1; ox++) {
            for (var oy = -1; oy <= 1; oy++) {
                var x = me.x + ox * (HALF + 6), y = me.y + oy * (HALF + 6);
                if (x < 0 || y < 0) continue;
                var code = mapcode(x, y);
                if (sections[code] || (asked[code] && now - asked[code] < 3000)) continue;
                asked[code] = now;
                send('request:map;1;' + x + ';' + y);
            }
        }
    }

    // ---- drawing ----
    function button(b, label, big) {
        if (img.button.naturalWidth) ctx.drawImage(img.button, 0, 0, 120, 60, b[0], b[1], b[2], b[3]);
        else { ctx.fillStyle = '#3b6fd4'; ctx.fillRect(b[0], b[1], b[2], b[3]); }
        ctx.fillStyle = 'white';
        ctx.font = (big ? '18px ' : '14px ') + FONT;
        ctx.textAlign = 'center';
        ctx.fillText(label, b[0] + b[2] / 2, b[1] + b[3] / 2 + (big ? 6 : 5));
        ctx.textAlign = 'left';
    }

    function drawLogin() {
        if (img.background.naturalWidth) ctx.drawImage(img.background, 0, 0, 720, 720, 0, 0, 600, 600);
        else { ctx.fillStyle = '#20324a'; ctx.fillRect(0, 0, 600, 600); }
        ctx.fillStyle = 'rgba(0,0,0,0.35)';
        ctx.fillRect(0, 0, 600, 70);
        ctx.fillStyle = 'rgba(0,0,0,0.5)';
        ctx.fillRect(0, 0, 600, 70);
        say('BYTEMON', 300, 47, 34, GREEN, 'center');
        drawMon('bitchu', 130, 35, 3, {});
        drawMon('floppit', 470, 35, 3, {});

        if (img.loginBox.naturalWidth) ctx.drawImage(img.loginBox, 150, 90);
        else { ctx.fillStyle = '#d8d8d8'; ctx.fillRect(150, 90, 300, 200); }
        ctx.fillStyle = 'black';
        ctx.font = '16px ' + FONT;
        var blink = Math.floor(Date.now() / 500) % 2 === 0 ? '_' : '';
        if (sessionUser) {
            ctx.fillText('Logged in as', 172, 150);
            ctx.font = '22px ' + FONT;
            ctx.fillText(sessionUser, 172, 184);
            ctx.font = '13px ' + FONT;
            ctx.fillText('Press Play Game to enter the world.', 172, 222);
        } else {
            ctx.fillText('Username: ' + username + (field === 0 ? blink : ''), 172, 150);
            ctx.fillText('Password: ' + new Array(password.length + 1).join('*') + (field === 1 ? blink : ''), 172, 190);
            ctx.font = '12px ' + FONT;
            ctx.fillText(touch ? 'Tap a line to type. Enter goes to the next.' : 'Type to fill in. Tab or Enter switches field.', 172, 232);
            ctx.fillText('Guests can play without an account.', 172, 252);
        }
        if (!waiting) {
            button(buttons.play, 'Play Game', true);
            button(buttons.guest, 'Play as guest', false);
            button(buttons.register, sessionUser ? 'Log out' : 'Register', false);
        }
        if (status) {
            ctx.font = '15px ' + FONT;
            var tw = ctx.measureText(status).width;
            ctx.fillStyle = 'rgba(0,0,0,0.6)';
            ctx.fillRect(300 - tw / 2 - 10, 432, tw + 20, 30);
            ctx.fillStyle = 'white';
            ctx.textAlign = 'center';
            ctx.fillText(status, 300, 452);
            ctx.textAlign = 'left';
        }
    }

    // Glide a drawn position toward the real one at the server's walking speed (5 tiles a second).
    function approach(obj, dt) {
        var step = dt * 5.5;
        ['x', 'y'].forEach(function (a) {
            var d = obj[a] - obj['d' + a];
            if (Math.abs(d) > 3 || Math.abs(d) <= step) obj['d' + a] = obj[a];
            else obj['d' + a] += d > 0 ? step : -step;
        });
    }

    function label(text, x, y, color) {
        if (!text) return;
        ctx.fillStyle = 'rgba(0,0,0,0.75)';
        ctx.fillText(text, x + 1, y + 1);
        ctx.fillStyle = color;
        ctx.fillText(text, x, y);
    }

    function drawGame(dt) {
        if (battle) {                       // a battle takes over the map
            drawBattle(dt);
            if (!compact) drawPanel();
            return;
        }
        approach(me, dt);
        var camX = me.dx - HALF, camY = me.dy - HALF;
        var baseX = Math.floor(camX), baseY = Math.floor(camY);
        var offX = (camX - baseX) * TILE, offY = (camY - baseY) * TILE;

        ctx.fillStyle = '#10161f';
        ctx.fillRect(0, 0, PANEL_X, H);
        ctx.save();
        ctx.beginPath(); ctx.rect(0, 0, PANEL_X, H); ctx.clip();
        for (var i = 0; i <= VIEW; i++) {
            for (var j = 0; j <= VIEW; j++) {
                var t = tileAt(baseX + i, baseY + j);
                if (t < 0) continue;
                ctx.drawImage(img.tiles, (t % 3) * 64, Math.floor(t / 3) * 64, 64, 64, Math.round(i * TILE - offX), Math.round(j * TILE - offY), TILE, TILE);
            }
        }
        drawWild(dt, camX, camY);
        ctx.font = '11px Verdana, sans-serif';
        ctx.textAlign = 'center';
        Object.keys(others).forEach(function (id) {
            var o = others[id];
            if (o.x === undefined || o.x < 0) return;
            approach(o, dt);
            var sx = (o.dx - camX) * TILE, sy = (o.dy - camY) * TILE;
            if (sx < -TILE || sy < -TILE || sx > PANEL_X || sy > H) return;
            ctx.drawImage(img.other, 0, 0, 64, 64, Math.round(sx), Math.round(sy), TILE, TILE);
            label(o.name, sx + TILE / 2, sy - 3, '#ffe9a8');
            if (busy[id]) { versus(sx + TILE / 2, sy - 16); ctx.font = '11px Verdana, sans-serif'; }
        });
        ctx.drawImage(img.me, 0, 0, 64, 64, HALF * TILE, HALF * TILE, TILE, TILE);
        label(me.name, HALF * TILE + TILE / 2, HALF * TILE - 3, 'white');
        if (target) {                       // where a click or tap is walking you
            if (target.x === me.x && target.y === me.y || Date.now() - target.at > 15000) target = null;
            else {
                var tx = (target.x - camX) * TILE, ty = (target.y - camY) * TILE;
                ctx.strokeStyle = 'rgba(255, 230, 90, 0.9)';
                ctx.lineWidth = 3;
                ctx.beginPath();
                ctx.moveTo(tx + 10, ty + 10); ctx.lineTo(tx + TILE - 10, ty + TILE - 10);
                ctx.moveTo(tx + TILE - 10, ty + 10); ctx.lineTo(tx + 10, ty + TILE - 10);
                ctx.stroke();
            }
        }
        ctx.restore();
        ctx.textAlign = 'left';
        if (compact) drawOverlay(); else drawPanel();
        drawMapExtras(camX, camY);
    }

    // the button that opens your collection
    function monsButton(x, y, w, h) {
        frameBox(x, y, w, h, GREEN, '#04120a');
        ctx.font = 'bold ' + (h > 26 ? 15 : 12) + 'px ' + MONO; ctx.fillStyle = GREEN; ctx.textAlign = 'center';
        ctx.fillText('BYTEMON ' + myMons.length, x + w / 2, y + h / 2 + (h > 26 ? 5 : 4));
        ctx.textAlign = 'left';
        if (!battle) hit(x, y, w, h, function () { showMons = !showMons; monPage = 0; });
    }

    // Phones: who and where you are at the top, the last few chat lines at the bottom, over the map.
    function drawOverlay() {
        ctx.fillStyle = 'rgba(0, 0, 0, 0.55)';
        ctx.fillRect(0, 0, PANEL_X, 34);
        ctx.fillStyle = 'white';
        ctx.font = '16px ' + FONT;
        var top = me.name + '   (' + me.x + ', ' + me.y + ')   ' + online + ' online';
        if (ctx.measureText(top).width > 420) top = me.name + '   ' + online + ' online';
        ctx.fillText(top, 10, 23);
        monsButton(PANEL_X - 34 - 124, 2, 118, 30);
        if (img.logout.naturalWidth) ctx.drawImage(img.logout, buttons.logout[0], buttons.logout[1], 34, 34);
        else { ctx.fillStyle = '#a33'; ctx.fillRect(buttons.logout[0], 0, 34, 34); }

        ctx.font = '17px Verdana, sans-serif';
        var lines = [], MAXW = PANEL_X - 24;
        chat.slice(-6).forEach(function (c) {
            var cur = '';
            ((c.name ? c.name + ': ' : '') + c.text).split(' ').forEach(function (wd) {
                var next = cur ? cur + ' ' + wd : wd;
                if (cur && ctx.measureText(next).width > MAXW) { lines.push({ t: cur, n: !c.name }); cur = wd; }
                else cur = next;
            });
            if (cur) lines.push({ t: cur, n: !c.name });
        });
        var show = lines.slice(-4);
        if (!show.length) return;
        ctx.fillStyle = 'rgba(0, 0, 0, 0.5)';
        ctx.fillRect(0, H - 12 - show.length * 24, PANEL_X, show.length * 24 + 12);
        for (var i = 0; i < show.length; i++) {
            ctx.fillStyle = show[i].n ? '#c8c8c8' : 'white';
            ctx.fillText(show[i].t, 12, H - 14 - (show.length - 1 - i) * 24);
        }
    }

    function drawPanel() {
        ctx.fillStyle = '#7d7d7d';
        ctx.fillRect(PANEL_X, 0, W - PANEL_X, H);
        ctx.fillStyle = '#6a6a6a';
        ctx.fillRect(PANEL_X, 0, W - PANEL_X, 40);
        ctx.fillStyle = 'black';
        ctx.font = '13px ' + FONT;
        ctx.fillText(me.name, 608, 17);
        ctx.fillText('x: ' + me.x + '   y: ' + me.y, 608, 33);
        if (img.logout.naturalWidth) ctx.drawImage(img.logout, buttons.logout[0], buttons.logout[1]);
        else { ctx.fillStyle = '#a33'; ctx.fillRect(800, 0, 40, 40); }

        ctx.fillStyle = 'black';
        ctx.fillText('Online: ' + online, 608, 60);
        monsButton(728, 45, 106, 22);
        ctx.fillStyle = 'black';
        ctx.font = '13px ' + FONT;
        var near = Object.keys(others).filter(function (id) {
            var o = others[id];
            return o.x >= 0 && o.name && Math.abs(o.x - me.x) <= HALF && Math.abs(o.y - me.y) <= HALF;
        }).map(function (id) { return others[id].name; });
        ctx.fillText('Nearby: ' + (near.length ? near.slice(0, 3).join(', ') + (near.length > 3 ? '...' : '') : 'nobody'), 608, 78);

        ctx.fillStyle = '#e9e9e9';
        ctx.fillRect(606, 92, 228, 500);
        ctx.strokeStyle = '#444';
        ctx.strokeRect(606.5, 92.5, 227, 499);
        ctx.font = '12px Verdana, sans-serif';
        var lines = [], MAXW = 214;
        chat.forEach(function (c) {
            var cur = '';
            ((c.name ? c.name + ': ' : '') + c.text).split(' ').forEach(function (wd) {
                while (ctx.measureText(wd).width > MAXW) {          // one very long word: break it
                    if (cur) { lines.push({ t: cur, n: !c.name }); cur = ''; }
                    var cut = wd.length;
                    while (cut > 1 && ctx.measureText(wd.substring(0, cut)).width > MAXW) cut--;
                    lines.push({ t: wd.substring(0, cut), n: !c.name });
                    wd = wd.substring(cut);
                }
                var next = cur ? cur + ' ' + wd : wd;
                if (ctx.measureText(next).width > MAXW) { lines.push({ t: cur, n: !c.name }); cur = wd; }
                else cur = next;
            });
            if (cur) lines.push({ t: cur, n: !c.name });
        });
        var show = lines.slice(-30);
        for (var i = 0; i < show.length; i++) {
            ctx.fillStyle = show[i].n ? '#555' : 'black';
            ctx.fillText(show[i].t, 612, 584 - (show.length - 1 - i) * 16);
        }
    }

    // =====================================================================
    // ByteMon: the creatures, the battles, your collection.
    // Everything is drawn in the style of an early-80s arcade cabinet:
    // black screen, phosphor green, chunky pixels, scanlines.
    // =====================================================================
    var MONO = '"Courier New", Courier, "Lucida Console", monospace';
    var GREEN = '#39ff6a', DIM = '#1c7a36', DARK = '#0c3317', AMBER = '#ffb000', RED = '#ff4d3d', PAPER = '#f4f1e4', CYAN = '#58c7ff';

    // 16x16 sprites, one character per pixel. '.' is empty.
    var SPRITES = {
        bitchu: {       // a pocket calculator: a face on its display, keys for a belly
            pal: { K: '#101418', B: '#d9d4b8', b: '#a8a38a', D: '#0f2a14', G: '#4dff7c', R: '#e0483a', W: '#f4f1e4', N: '#5b5f6b' },
            rows: [
                '....KKKKKKKK....',
                '...KBBBBBBBBK...',
                '...KBDDDDDDBK...',
                '...KBDGDDGDBK...',
                '...KBDGDDGDBK...',
                '...KBDDGGDDBK...',
                '...KBDDDDDDBK...',
                '..KKBBBBBBBBKK..',
                '.KBKBRBWBWBNKBK.',
                '.KKKBBBBBBBBKKK.',
                '...KBWBWBWBNK...',
                '...KBBBBBBBBK...',
                '...KBWBWBWBRK...',
                '...KbbbbbbbbK...',
                '...KKKKKKKKKK...',
                '...KKK....KKK...'
            ]
        },
        floppit: {      // a 3.5 inch floppy disk: metal shutter on top, its face on the label
            pal: { K: '#101418', F: '#2b50c8', f: '#1b3590', S: '#c9ced6', s: '#6f7682', W: '#f4f1e4', P: '#e0483a', E: '#101418', T: '#58c7ff' },
            rows: [
                '.KKKKKKKKKKKKK..',
                '.KFFSSSSSSSFFKK.',
                '.KFFSSSSssSFFFK.',
                '.KFFSSSSssSFFFK.',
                '.KFFSSSSSSSFFFK.',
                '.KFFFFFFFFFFFFK.',
                '.KFWWWWWWWWWWFK.',
                '.KFWPPPPPPPPWFK.',
                '.KFWWEWWWWEWWFK.',
                '.KFWWEWWWWEWWFK.',
                '.KFWWWWWWWWWWFK.',
                '.KFWWWEEEEWWWFK.',
                '.KffffffffffffK.',
                '.KKKKKKKKKKKKKK.',
                '...KK......KK...',
                '..KKK......KKK..'
            ],
            beg: [      // begging for mercy: rows 8 to 12, two frames of tears
                ['.KFWEEWWWWEEWFK.', '.KFWWTWWWWTWWFK.', '.KFWWWWWWWWWWFK.', '.KFWWWWEEWWWWFK.', '.KffffEEffffffK.'],
                ['.KFWEEWWWWEEWFK.', '.KFWWWWWWWWWWFK.', '.KFWWTWWWWTWWFK.', '.KFWWWEEEEWWWFK.', '.KffffffffffffK.']
            ]
        },
        sudo: {
            pal: { K: '#101418', C: '#f5c518', c: '#b8860b', S: '#3a3f47', T: '#06120a', G: '#39ff6a', R: '#ff3d3d', r: '#7a1010' },
            eyes: [[5, 6], [10, 6]],
            rows: [
                '...C...CC...C...',
                '...CC.CCCC.CC...',
                '...CcCCccCCcC...',
                '.KKKKKKKKKKKKKK.',
                '.KSSSSSSSSSSSSK.',
                '.KSTTTTTTTTTTSK.',
                '.KSTRRTTTTRRTSK.',
                '.KSTrRTTTTRrTSK.',
                '.KSTTTTTTTTTTSK.',
                '.KSTGTTTTTTTTSK.',
                '.KSTTGTTTTTTTSK.',
                '.KSTGTTGGGGTTSK.',
                '.KSSSSSSSSSSSSK.',
                '.KKKKKKKKKKKKKK.',
                '.....KSSSSK.....',
                '...KKKKKKKKKK...'
            ]
        },
        usbee: {
            pal: { K: '#101418', Y: '#ffd21f', B: '#1a1a1a', W: '#cfe9ff', w: '#8fbfe6', M: '#c9ced6', m: '#6f7682', E: '#ffffff', P: '#e0483a' },
            eyes: [[9, 6]],
            rows: [
                '................',
                '.....WW..WW.....',
                '....WwWWWWwW....',
                '.....WWWWWW.....',
                '..KKKKKKKKKK....',
                '.KYBBYYBBYYYKKK.',
                '.KYBBYYBBYEKMmMK',
                '.KYBBYYBBYKKMMMK',
                'KKYBBYYBBYYYMmMK',
                '.KYBBYYBBYPYKKK.',
                '..KKKKKKKKKK....',
                '...K..K..K......',
                '..K..K..K.......',
                '................',
                '................',
                '................'
            ]
        },
        wifido: {
            pal: { K: '#101418', A: '#58c7ff', W: '#e8e2d0', w: '#b9b29d', D: '#2b2f36', G: '#39ff6a', g: '#ffb000', N: '#101418', P: '#ff7aa8' },
            eyes: [[4, 8], [11, 8]],
            rows: [
                '................',
                '.K....AAAA....K.',
                '.K...A....A...K.',
                '.K.....AA.....K.',
                '.K............K.',
                '.K............K.',
                '.KKKKKKKKKKKKKK.',
                '.KWWWWWWWWWWWWK.',
                '.KWWKWWWWWWKWWK.',
                '.KWWWWWKKWWWWWK.',
                '.KWWWWWWPPWWWWK.',
                '.KwwwwwwPwwwwwK.',
                '.KDGDGDgDGDDDDK.',
                '.KKKKKKKKKKKKKK.',
                '..KK........KK..',
                '................'
            ]
        },
        windows: {
            pal: { K: '#101418', T: '#9aa5b1', t: '#c9d1db', S: '#d0d0d0', R: '#e0483a', B: '#1f5fc4', W: '#ffffff', w: '#9cc0ff' },
            eyes: [[4, 6], [4, 9]],
            rows: [
                '................',
                '.KKKKKKKKKKKKKK.',
                '.KtTTTTTTTTSSRK.',
                '.KKKKKKKKKKKKKK.',
                '.KBBBBBBBBBBBBK.',
                '.KBBBBBBBBBBBBK.',
                '.KBBWBBBWBBBBBK.',
                '.KBBBBBWBBBBBBK.',
                '.KBBBBBWBBBBBBK.',
                '.KBBWBBBWBBBBBK.',
                '.KBBBBBBBBBBBBK.',
                '.KBBwwwwwwwBBBK.',
                '.KBBwwwwBBBBBBK.',
                '.KKKKKKKKKKKKKK.',
                '...KK......KK...',
                '................'
            ]
        },
        blockchain: {
            pal: { K: '#101418', L: '#ffc46b', O: '#f7931a', o: '#b86a0f', M: '#9aa1ab', m: '#5b616b', E: '#101418' },
            eyes: [[3, 4], [11, 10]],
            rows: [
                '................',
                '.KKKKKKK........',
                '.KLLLLLKK.......',
                '.KOOOOOoK.......',
                '.KOEOEOoK.......',
                '.KOOOOOoK.......',
                '.KOEEEOoKMM.....',
                '.KKKKKKKKm.M....',
                '........M.mM....',
                '.........MMKKKKK',
                '.........KLLLLLK',
                '.........KOEOEOK',
                '.........KOOOOoK',
                '.........KOEEEoK',
                '.........KKKKKKK',
                '................'
            ]
        },
        trojan: {
            pal: { K: '#101418', H: '#9c6a35', h: '#5e3b1a', Y: '#e0b04a', W: '#8f9399', w: '#4a4e55', E: '#ffffff' },
            eyes: [[11, 3]],
            rows: [
                '..........KK....',
                '.........KHHK...',
                '........KHHHHK..',
                '.......KHHHKHHK.',
                '......YKHHHHHHHK',
                '.....YKHHHHKKKK.',
                '....YKHHHHK.....',
                '..KKKKHHHHK.....',
                '.KHHHHHHHHHK....',
                '.KHhhhHHHHHK....',
                '.KHhHhHHHHHK....',
                '.KHhhhHHHHHK....',
                '.KHHHHHHHHHK....',
                '..KhK..KhK......',
                '.KKKKKKKKKKK....',
                '..WwW...WwW.....'
            ]
        },
        qwerty: {
            pal: { K: '#101418', G: '#e6e3da', g: '#b8b4a8', D: '#2a2a2a', P: '#ff7aa8' },
            eyes: [[5, 8], [10, 8]],
            rows: [
                '................',
                '..KKKKKKKKKKKK..',
                '.KgGGGGGGGGGGgK.',
                '.KgGDDDGGGGGGgK.',
                '.KgGDGDGGGGGGgK.',
                '.KgGDDDGGGGGGgK.',
                '.KgGGGGDGGGGGgK.',
                '.KgGGGGGGGGGGgK.',
                '.KgGGKGGGGKGGgK.',
                '.KgGGGGGGGGGGgK.',
                '.KgGGGKPPKGGGgK.',
                '.KggggggggggggK.',
                '.KKKKKKKKKKKKKK.',
                '...KK......KK...',
                '................',
                '................'
            ]
        },
        cursory: {
            pal: { K: '#101418', M: '#d6d8dc', m: '#9aa0a8', C: '#3a3f47', S: '#5b5f6b', P: '#ff7aa8' },
            eyes: [[6, 8], [9, 8]],
            rows: [
                '.......CC.......',
                '......C..C......',
                '.........C......',
                '....KKKKKKKK....',
                '...KMMMKSKMMMK..',
                '...KMMMKSKMMMK..',
                '...KMMMKKKMMMK..',
                '...KMMMMMMMMMK..',
                '...KMMKMMKMMMK..',
                '...KMMMMMMMMMK..',
                '...KMMMMPPMMMK..',
                '...KmMMMMMMMmK..',
                '....KmmmmmmmK...',
                '.....KKKKKKK....',
                '................',
                '................'
            ]
        },
        printergeist: {
            pal: { K: '#101418', P: '#d8d8d0', p: '#a5a59a', W: '#ffffff', E: '#101418', G: '#39ff6a', w: '#cfd8ff' },
            eyes: [[5, 1], [9, 1]],
            rows: [
                '....WWWWWWW.....',
                '....WEWWWEW.....',
                '....WWWWWWW.....',
                '....WWWEWWW.....',
                '....WWEWEWW.....',
                '..KKKKKKKKKKKK..',
                '.KPPPPPPPPPPPPK.',
                '.KPPPPPPPPPGPPK.',
                '.KppppppppppppK.',
                '.KPKKKKKKKKKKPK.',
                '.KPPPPPPPPPPPPK.',
                '.KKKKKKKKKKKKKK.',
                '..w..w..w..w....',
                '...w..w..w..w...',
                '..w..w..w..w....',
                '................'
            ]
        },
        recursaur: {
            pal: { K: '#101418', D: '#3fae49', d: '#2a7a33', W: '#ffffff', E: '#101418', Y: '#ffd21f' },
            eyes: [[10, 2]],
            rows: [
                '........KKKKK...',
                '.......KDDDDDK..',
                '.......KDWEDDDK.',
                '.......KDDDDDDDK',
                '.......KDDDKKKK.',
                '..K...KDDDDK....',
                '.KDK.KDDDDDDK...',
                '.KDDKDDYDDYDK...',
                '..KDDDYDddYDDK..',
                '...KDDYDddYDK...',
                '....KDDYDYDDK...',
                '....KDDKKDDK....',
                '....KdK..KdK....',
                '....KKK..KKK....',
                '................',
                '................'
            ]
        }
    };

    function noise(a, b) {                                  // 0..1, the same every time for the same a, b
        var h = (a * 374761393 + b * 668265263) | 0;
        h = (h ^ (h >>> 13)) * 1274126177 | 0;
        return ((h ^ (h >>> 16)) >>> 0) / 4294967295;
    }

    // Draw a ByteMon centred on (cx, cy). o: flash (all white), beg, glitch (corrupted), dissolve 0..1 (being deleted)
    function drawMon(sp, cx, cy, scale, o) {
        var s = SPRITES[sp] || SPRITES.floppit, now = Date.now();
        o = o || {};
        var rows = s.rows;
        if (o.beg && s.beg) {
            rows = rows.slice();
            var f = s.beg[Math.floor(now / 260) % 2];
            for (var k = 0; k < f.length; k++) rows[8 + k] = f[k];
        }
        var x0 = Math.round(cx - 8 * scale), y0 = Math.round(cy - 8 * scale);
        for (var y = 0; y < 16; y++) {
            var shift = 0;
            if (o.glitch && noise(y, Math.floor(now / 110)) < 0.28) shift = (noise(y + 31, Math.floor(now / 110)) < 0.5 ? -2 : 2) * scale;
            for (var x = 0; x < 16; x++) {
                var c = rows[y].charAt(x);
                if (c === '.') continue;
                var px = x0 + x * scale + shift, py = y0 + y * scale;
                if (o.dissolve) {
                    var n = noise(x * 17 + 3, y * 29 + 7);
                    if (n < o.dissolve * 1.15) continue;
                    py += o.dissolve * n * 46 * (scale / 8);
                    px += (noise(y, x) - 0.5) * o.dissolve * 30 * (scale / 8);
                }
                ctx.fillStyle = o.flash ? '#ffffff' : (o.glitch && shift && c !== 'K' ? CYAN : s.pal[c]);
                ctx.fillRect(Math.round(px), Math.round(py), Math.ceil(scale), Math.ceil(scale));
            }
        }
        if (o.beg && !s.beg && s.eyes) {                    // begging: tears run down from its eyes
            ctx.fillStyle = CYAN;
            s.eyes.forEach(function (e, i) {
                for (var d = 0; d < 2; d++) {
                    var k = ((now / 520) + d * 0.5 + i * 0.3) % 1;
                    ctx.fillRect(x0 + e[0] * scale, Math.round(y0 + (e[1] + 1 + k * 5) * scale), Math.ceil(scale), Math.ceil(scale));
                }
            });
        }
    }

    // one BitChu, or 2, 4 or 8 of them
    function drawCrowd(f, cx, cy, scale, o) {
        var n = f.copies || 1, now = Date.now();
        var layout = n >= 8 ? { cols: 4, rows: 2, s: 0.44 } : n >= 4 ? { cols: 2, rows: 2, s: 0.56 } : n >= 2 ? { cols: 2, rows: 1, s: 0.74 } : { cols: 1, rows: 1, s: 1 };
        var sc = Math.max(2, Math.round(scale * layout.s)), gap = sc * 17;
        for (var i = 0; i < layout.cols * layout.rows; i++) {
            var col = i % layout.cols, row = Math.floor(i / layout.cols);
            var x = cx + (col - (layout.cols - 1) / 2) * gap, y = cy + (row - (layout.rows - 1) / 2) * gap;
            y += Math.round(Math.sin(now / 300 + i * 1.7) * 2);     // each one bobs on its own
            drawMon(f.sp, x, y, sc, o);
        }
    }

    function mono(size) { return 'bold ' + Math.round(size * (compact ? 1.25 : 1)) + 'px ' + MONO; }

    function say(s, x, y, size, color, align) {
        ctx.font = mono(size); ctx.fillStyle = color; ctx.textAlign = align || 'left';
        ctx.fillText(s, x, y); ctx.textAlign = 'left';
    }

    // text that shrinks until it fits in maxW
    function fit(s, x, y, size, color, maxW, align) {
        var px = Math.round(size * (compact ? 1.25 : 1));
        do { ctx.font = 'bold ' + px + 'px ' + MONO; px--; } while (ctx.measureText(s).width > maxW && px > 8);
        ctx.fillStyle = color; ctx.textAlign = align || 'left';
        ctx.fillText(s, x, y); ctx.textAlign = 'left';
    }

    function wrap(s, maxW) {                                // ctx.font must be set
        var lines = [], cur = '';
        s.split(' ').forEach(function (w) {
            var next = cur ? cur + ' ' + w : w;
            if (cur && ctx.measureText(next).width > maxW) { lines.push(cur); cur = w; } else cur = next;
        });
        if (cur) lines.push(cur);
        return lines;
    }

    function frameBox(x, y, w, h, color, fill) {
        ctx.fillStyle = fill || '#020403'; ctx.fillRect(x, y, w, h);
        ctx.strokeStyle = color; ctx.lineWidth = 2; ctx.strokeRect(x + 1, y + 1, w - 2, h - 2);
    }

    var hits = [];                                          // what can be clicked this frame: {x, y, w, h, act}
    function hit(x, y, w, h, act) { hits.push({ x: x, y: y, w: w, h: h, act: act }); }

    function arcadeButton(label, sub, x, y, w, h, on, color, act) {
        frameBox(x, y, w, h, on ? color : DARK, on ? '#04120a' : '#020403');
        fit(label, x + w / 2, y + (sub ? h / 2 - 2 : h / 2 + 6), 18, on ? color : DARK, w - 12, 'center');
        if (sub) fit(sub, x + w / 2, y + h / 2 + 17, 11, on ? DIM : DARK, w - 10, 'center');
        if (on && act) hit(x, y, w, h, act);
    }

    var scan = null;
    function scanlines() {                                  // the lines of a picture tube, and darker corners
        if (!scan) {
            scan = document.createElement('canvas'); scan.width = PANEL_X; scan.height = H;
            var c = scan.getContext('2d');
            c.fillStyle = 'rgba(0, 0, 0, 0.26)';
            for (var y = 0; y < H; y += 3) c.fillRect(0, y, PANEL_X, 1);
            var g = c.createRadialGradient(PANEL_X / 2, H / 2, H * 0.35, PANEL_X / 2, H / 2, H * 0.75);
            g.addColorStop(0, 'rgba(0,0,0,0)'); g.addColorStop(1, 'rgba(0,0,0,0.55)');
            c.fillStyle = g; c.fillRect(0, 0, PANEL_X, H);
        }
        ctx.drawImage(scan, 0, 0);
    }

    // ---- what the server has told us ----
    var wild = {};                  // id -> {sp, x, y, dx, dy, busy}
    var myMons = [];                // [{id, sp, name}]
    var kinds = {};                 // species id -> {title, health, moves}
    var busy = {};                  // player id -> true while they are in a battle
    var battle = null;              // the battle as the server last described it
    var battleLog = [], logAt = 0;
    var bv = null;                  // how the battle is being shown: gliding health, floating numbers, the last move
    var challenge = null;           // {id, name, until}: someone wants to battle you
    var offer = null;               // {id, until}: the BATTLE button over a player you clicked
    var showMons = false, monPage = 0, monPick = '0';

    function monMessage(m) {
        var now = Date.now();
        if (m.indexOf('wild:') === 0) {
            var seen = {};
            m.substring(5).split(';').forEach(function (e) {
                if (!e) return;
                var w = e.split(','), x = +w[2], y = +w[3], o = wild[w[0]];
                if (!o) o = wild[w[0]] = { sp: w[1], dx: x, dy: y };
                o.x = x; o.y = y; o.busy = w[4] === '1';
                seen[w[0]] = true;
            });
            Object.keys(wild).forEach(function (id) { if (!seen[id]) delete wild[id]; });
        } else if (m.indexOf('mons:') === 0) {
            myMons = JSON.parse(m.substring(5));
        } else if (m.indexOf('species:') === 0) {
            JSON.parse(m.substring(8)).forEach(function (k) { kinds[k.id] = k; });
        } else if (m.indexOf('busy:') === 0) {
            var bz = m.split(':');
            if (bz[2] === '1') busy[bz[1]] = true; else delete busy[bz[1]];
        } else if (m.indexOf('challenge:') === 0) {
            var ch = m.split(':');
            challenge = { id: ch[1], until: now + (+ch[2]), total: +ch[2], name: ch.slice(3).join(':') };
        } else if (m === 'challengeoff') {
            challenge = null;
        } else if (m.indexOf('battlelog:') === 0) {
            battleLog.push(m.substring(10));
            if (battleLog.length > 40) battleLog.shift();
            logAt = now;
        } else if (m.indexOf('battle:') === 0) {
            var b = JSON.parse(m.substring(7));
            b.at = now;
            if (!battle || !bv || (battle.phase === 'over' && b.phase !== 'over')) {   // a battle begins
                bv = { you: null, foe: null, floats: [], seq: 0, moveAt: 0, sayAt: 0, said: '' };
                Object.keys(held).forEach(function (d) { delete held[d]; });
                target = null; offer = null; challenge = null; showMons = false; monPage = 0;
                chatInput.blur();
            }
            ['you', 'foe'].forEach(function (side) {        // numbers float off whoever's health changed
                var was = battle && battle[side], is = b[side];
                if (was && is && was.hp !== is.hp)
                    bv.floats.push({ side: side, text: (is.hp > was.hp ? '+' : '') + (is.hp - was.hp), at: now, good: is.hp > was.hp });
                if (is && bv[side] === null) bv[side] = is.hp;
            });
            if (b.seq !== bv.seq) {
                bv.seq = b.seq; bv.moveAt = now; bv.who = b.lastWho; bv.move = b.lastMove;
                var target = b.lastWho === 'you' ? 'foe' : 'you';      // did the move hurt the other one?
                bv.hitOther = !!(battle && battle[target] && b[target] && b[target].hp < battle[target].hp);
            }
            if (b.say !== bv.said) { bv.said = b.say; bv.sayAt = now; }
            if (b.phase === 'over' && (!battle || battle.phase !== 'over')) bv.overAt = now;
            battle = b;
        } else return false;
        return true;
    }

    function endBattle() { battle = null; bv = null; battleLog = []; }

    function resetMons() {
        wild = {}; myMons = []; busy = {}; challenge = null; offer = null; showMons = false;
        endBattle();
    }

    // ---- the map: wild ByteMon wandering about, and who is in a battle ----
    function drawWild(dt, camX, camY) {
        var now = Date.now();
        Object.keys(wild).forEach(function (id) {
            var w = wild[id];
            approach(w, dt * 0.5);
            var sx = (w.dx - camX) * TILE, sy = (w.dy - camY) * TILE;
            if (sx < -TILE || sy < -TILE || sx > PANEL_X || sy > H) return;
            ctx.fillStyle = 'rgba(0, 0, 0, 0.3)';
            ctx.beginPath(); ctx.ellipse(sx + TILE / 2, sy + TILE - 5, 13, 4, 0, 0, Math.PI * 2); ctx.fill();
            drawMon(w.sp, sx + TILE / 2, sy + TILE / 2 - 1 + Math.round(Math.sin(now / 280 + (+id)) * 1.5), 2, {});
            if (w.busy) versus(sx + TILE / 2, sy - 2);
        });
    }

    function versus(x, y) {                                 // the little sign over anyone who is in a battle
        ctx.fillStyle = '#020403'; ctx.fillRect(x - 13, y - 11, 26, 14);
        ctx.strokeStyle = AMBER; ctx.lineWidth = 1; ctx.strokeRect(x - 12.5, y - 10.5, 25, 13);
        ctx.font = 'bold 11px ' + MONO; ctx.fillStyle = AMBER; ctx.textAlign = 'center';
        ctx.fillText('VS', x, y);
    }

    // over the map: the BATTLE button on a player you clicked, a challenge to answer, your collection
    function drawMapExtras(camX, camY) {
        var now = Date.now();
        if (offer) {
            var o = others[offer.id];
            if (!o || now > offer.until || Math.abs(o.x - me.x) > 3 || Math.abs(o.y - me.y) > 3 || busy[offer.id]) offer = null;
            else {
                var bx = (o.dx - camX) * TILE + TILE / 2, by = (o.dy - camY) * TILE - 46, id = offer.id;
                bx = Math.max(84, Math.min(PANEL_X - 84, bx)); by = Math.max(40, by);
                arcadeButton('BATTLE ' + o.name.toUpperCase(), null, bx - 80, by, 160, 30, true, AMBER, function () { send('mon:challenge:' + id); offer = null; });
            }
        }
        if (challenge) {
            if (now > challenge.until) challenge = null;
            else {
                frameBox(90, 200, 420, 170, AMBER);
                say('CHALLENGE!', 300, 236, 24, AMBER, 'center');
                fit(challenge.name.toUpperCase() + ' WANTS A BYTEMON BATTLE', 300, 264, 15, GREEN, 390, 'center');
                fit('THE WINNER TAKES THE LOSER\'S BYTEMON', 300, 286, 12, DIM, 390, 'center');
                ctx.fillStyle = DARK; ctx.fillRect(110, 298, 380, 6);
                ctx.fillStyle = AMBER; ctx.fillRect(110, 298, 380 * (challenge.until - now) / challenge.total, 6);
                arcadeButton('ACCEPT', null, 110, 316, 180, 40, true, GREEN, function () { send('mon:accept'); challenge = null; });
                arcadeButton('DECLINE', null, 310, 316, 180, 40, true, RED, function () { send('mon:decline'); challenge = null; });
            }
        }
        if (showMons) drawCollection();
    }

    // a page of ByteMon cards; pick(mon) is called when one is clicked
    function monGrid(list, top, selected, pick) {
        var per = 8, pages = Math.max(1, Math.ceil(list.length / per));
        if (monPage >= pages) monPage = pages - 1;
        list.slice(monPage * per, monPage * per + per).forEach(function (m, i) {
            var x = 24 + (i % 4) * 140, y = top + Math.floor(i / 4) * 150, sel = selected === m.id;
            frameBox(x, y, 132, 140, sel ? AMBER : DIM, sel ? '#141000' : '#020403');
            drawMon(m.sp, x + 66, y + 58, 5, {});
            var parts = m.name.split(' #');
            fit((monPage * per + i + 1) + ' ' + parts[0].toUpperCase(), x + 66, y + 114, 14, sel ? AMBER : GREEN, 122, 'center');
            if (parts[1]) fit('#' + parts[1], x + 66, y + 131, 11, DIM, 122, 'center');
            hit(x, y, 132, 140, function () { pick(m); });
        });
        if (pages > 1) {
            arcadeButton('<', null, 200, top + 304, 50, 32, monPage > 0, GREEN, function () { monPage--; });
            say((monPage + 1) + '/' + pages, 300, top + 326, 14, GREEN, 'center');
            arcadeButton('>', null, 350, top + 304, 50, 32, monPage < pages - 1, GREEN, function () { monPage++; });
        }
    }

    function drawCollection() {
        ctx.fillStyle = 'rgba(2, 4, 3, 0.94)'; ctx.fillRect(0, 0, PANEL_X, H);
        hit(0, 0, PANEL_X, H, function () { });                 // clicks don't fall through to the map
        say('YOUR BYTEMON', 24, 44, 24, GREEN);
        say(myMons.length + ' OF 64', 576, 44, 14, DIM, 'right');
        monGrid(myMons, 62, monPick, function (m) { monPick = m.id; });
        var m = myMons.filter(function (x) { return x.id === monPick; })[0] || myMons[0];
        var k = m && kinds[m.sp];
        if (k) {
            frameBox(24, 402, 552, 138, DIM);
            fit(m.name.toUpperCase() + '   ' + (k.rarity || '').toUpperCase() + '   HEALTH ' + k.health, 36, 420, 14, AMBER, 528);
            ctx.font = mono(11);
            wrap((k.about || '').toUpperCase(), 528).slice(0, 2).forEach(function (l, n) { say(l, 36, 436 + n * 13, 11, CYAN); });
            k.moves.forEach(function (mv, i) {
                fit(mv.n, 36, 468 + i * 14, 12, GREEN, 130);
                fit(mv.i.toUpperCase(), 170, 468 + i * 14, 11, DIM, 395);
            });
        }
        arcadeButton('CLOSE', null, 220, 546, 160, 40, true, GREEN, function () { showMons = false; });
        scanlines();
    }

    // ---- the battle screen ----
    var RESULT = { caught: ['CAUGHT!', GREEN], deleted: ['DELETED', RED], won: ['YOU WIN', GREEN], lost: ['YOU LOSE', RED], draw: ['DRAW', AMBER], ran: ['GOT AWAY', AMBER] };

    function healthBox(f, x, y, title, now) {
        frameBox(x, y, 272, 78, DIM);
        fit(title.toUpperCase(), x + 12, y + 22, 15, GREEN, 248);
        var side = f === battle.you ? 'you' : 'foe';
        var shown = bv[side] === null ? f.hp : bv[side];
        var low = f.hp * 4 <= f.max;
        var seg = Math.min(13, 248 / f.max);                // one block per point of health, narrower for the big ones
        for (var i = 0; i < f.max; i++) {
            ctx.fillStyle = i < Math.round(shown) ? (low ? (Math.floor(now / 250) % 2 ? RED : '#7a1d15') : GREEN) : DARK;
            ctx.fillRect(Math.round(x + 12 + i * seg), y + 32, Math.max(2, Math.round(seg) - 2), 12);
        }
        say('HP ' + f.hp + '/' + f.max, x + 12, y + 66, 13, low ? RED : GREEN);
        var tags = f.tags || [];
        if (tags.length) fit(tags.join(' '), x + 260, y + 66, 12, CYAN, 160, 'right');
    }

    function drawBattle(dt) {
        var b = battle, now = Date.now(), i;
        ctx.fillStyle = '#020403'; ctx.fillRect(0, 0, PANEL_X, H);
        if (b.phase === 'pick' || !b.you || !b.foe) { drawPicker(now); scanlines(); return; }

        // the floor: a grid running to the horizon, like a vector game
        ctx.strokeStyle = 'rgba(57, 255, 106, 0.13)'; ctx.lineWidth = 1;
        for (i = 0; i < 9; i++) { var gy = 205 + i * i * 2.4; ctx.beginPath(); ctx.moveTo(0, gy); ctx.lineTo(PANEL_X, gy); ctx.stroke(); }
        for (i = -8; i <= 8; i++) { ctx.beginPath(); ctx.moveTo(300 + i * 18, 205); ctx.lineTo(300 + i * 95, 360); ctx.stroke(); }

        say('BYTEMON', 20, 28, 20, GREEN);
        say((b.kind === 'pvp' ? 'VS ' + b.foeName.toUpperCase() + '  ' : '') + 'ROUND ' + b.round, 580, 28, 14, DIM, 'right');

        // health glides to where it should be
        ['you', 'foe'].forEach(function (s) {
            var d = b[s].hp - bv[s];
            bv[s] = Math.abs(d) < 0.15 ? b[s].hp : bv[s] + d * Math.min(1, dt * 7);
        });
        healthBox(b.foe, 20, 44, b.foe.name, now);
        healthBox(b.you, 308, 250, b.you.name, now);

        // the two ByteMon. Whoever just moved lunges; whoever was just hit flashes.
        var t = (now - bv.moveAt) / 320, lunge = t < 1 && bv.move !== 'BEG' && bv.move !== 'CATCH' ? Math.sin(t * Math.PI) * 26 : 0;
        var hurt = {};
        bv.floats.forEach(function (f) { if (!f.good && now - f.at < 380 && Math.floor((now - f.at) / 70) % 2 === 0) hurt[f.side] = true; });
        var over = b.phase === 'over', gone = over ? Math.min(1, (now - bv.overAt) / 1500) : 0;
        var foeOpt = { beg: b.begging, glitch: b.foe.corrupted, flash: hurt.foe }, youOpt = { glitch: b.you.corrupted, flash: hurt.you };
        var foeScale = 8, showFoe = true, showYou = true;
        if (over && b.result === 'deleted') { foeOpt.dissolve = gone; foeOpt.beg = b.begging; showFoe = gone < 1; }
        if (over && b.result === 'won') {
            if (b.foe.sp === 'bitchu') showFoe = Math.floor(now / 160) % 2 === 0;      // a beaten BitChu only crashes
            else { foeOpt.dissolve = gone; showFoe = gone < 1; }
        }
        if (over && b.result === 'caught') { foeScale = Math.max(0, 8 * (1 - gone * 1.4)); showFoe = foeScale >= 1; }
        if (over && b.result === 'lost') {
            if (b.you.sp === 'bitchu') showYou = Math.floor(now / 160) % 2 === 0;    // crashed: it blinks, then reboots
            else { youOpt.dissolve = gone; showYou = gone < 1; }
        }
        var tremble = b.begging && !over ? Math.round(Math.sin(now / 40) * 1.5) : 0;
        ctx.strokeStyle = DIM; ctx.lineWidth = 2;
        ctx.beginPath(); ctx.ellipse(455, 222, 86, 14, 0, 0, Math.PI * 2); ctx.stroke();
        ctx.beginPath(); ctx.ellipse(150, 350, 100, 16, 0, 0, Math.PI * 2); ctx.stroke();
        if (showFoe) drawCrowd(b.foe, 455 + tremble - (bv.who === 'foe' ? lunge : 0), 160 + (bv.who === 'foe' ? lunge * 0.5 : 0), foeScale, foeOpt);
        if (showYou) drawCrowd(b.you, 150 + (bv.who === 'you' ? lunge : 0), 284 - (bv.who === 'you' ? lunge * 0.5 : 0), 8, youOpt);

        // an attack is a row of bits thrown across the screen
        if (bv.hitOther && t < 1) {
            var fromFoe = bv.who === 'foe', ax = fromFoe ? 455 : 150, ay = fromFoe ? 160 : 284, zx = fromFoe ? 150 : 455, zy = fromFoe ? 284 : 160;
            for (i = 0; i < 6; i++) {
                var k = t - i * 0.07;
                if (k > 0 && k < 1) say(String((i + Math.floor(now / 60)) % 2), ax + (zx - ax) * k, ay + (zy - ay) * k, 18, PAPER, 'center');
            }
        }
        // numbers float up from whoever's health changed
        bv.floats = bv.floats.filter(function (f) { return now - f.at < 1100; });
        bv.floats.forEach(function (f) {
            var k = (now - f.at) / 1100, fx = f.side === 'foe' ? 455 : 150, fy = (f.side === 'foe' ? 110 : 230) - k * 46;
            ctx.globalAlpha = 1 - k * k;
            say(f.text, fx, fy, 30, f.good ? GREEN : RED, 'center');
            ctx.globalAlpha = 1;
        });

        // what the wild one is pleading, a letter at a time
        if (b.say && !over) {
            ctx.font = mono(13);
            var lines = wrap(b.say.substring(0, Math.floor((now - bv.sayAt) / 28)), 250), bh = 20 + Math.max(1, lines.length) * 18;
            frameBox(20, 130, 278, bh, PAPER);
            ctx.fillStyle = PAPER; ctx.beginPath(); ctx.moveTo(298, 142); ctx.lineTo(332, 150); ctx.lineTo(298, 158); ctx.fill();
            lines.forEach(function (l, n) { say(l, 32, 152 + n * 18, 13, PAPER); });
        }

        // the last three lines of the log, the newest being typed out
        frameBox(20, 366, 560, 84, DIM);
        ctx.font = mono(13);
        var rows = [];
        battleLog.slice(-3).forEach(function (l, n, all) {
            var last = n === all.length - 1, textLine = '> ' + (last ? l.substring(0, Math.floor((now - logAt) / 14)) : l).toUpperCase();
            wrap(textLine, 536).forEach(function (w) { rows.push({ t: w, last: last }); });
        });
        rows = rows.slice(-3);
        rows.forEach(function (r, n) {
            say(r.t + (n === rows.length - 1 && Math.floor(now / 300) % 2 ? '_' : ''), 32, 390 + n * 23, 13, r.last ? GREEN : DIM);
        });

        if (over) { drawResult(now); scanlines(); return; }

        // your four moves, and CATCH and RUN against a wild one
        var left = Math.max(0, Math.ceil((b.ms - (now - b.at)) / 1000));
        // four moves in two rows of two; five (BitChu) in rows of three
        var cols = b.moves.length > 4 ? 3 : 2, bw = cols === 3 ? 130 : 200, gap = 8;
        b.moves.forEach(function (m, n) {
            var x = 20 + (n % cols) * (bw + gap), y = 460 + Math.floor(n / cols) * 66, on = b.yourTurn && m.ok;
            arcadeButton((n + 1) + ' ' + m.n, (m.ok ? m.i : m.why).toUpperCase(), x, y, bw, 58, on, GREEN, function () { b.yourTurn = false; send('mon:move:' + n); });
        });
        if (b.kind === 'wild') {
            var pulse = b['catch'] && Math.floor(now / 300) % 2;
            arcadeButton('CATCH', b['catch'] ? 'IT\'S WEAK ENOUGH' : 'AT 1/4 HEALTH', 436, 460, 144, 58, b['catch'], pulse ? PAPER : AMBER, function () { b.yourTurn = false; send('mon:catch'); });
            arcadeButton('RUN', '50/50', 436, 526, 144, 58, b.run, AMBER, function () { b.yourTurn = false; send('mon:run'); });
        } else {
            frameBox(436, 460, 144, 124, DIM);
            fit(b.yourTurn ? 'YOUR MOVE' : 'WAITING', 508, 500, 16, b.yourTurn ? GREEN : DIM, 130, 'center');
            say('0:' + (left < 10 ? '0' : '') + left, 508, 540, 26, left <= 5 ? RED : AMBER, 'center');
        }
        if (!b.yourTurn && b.kind === 'wild') fit(b.begging ? '' : 'THE WILD ONE IS THINKING...', 300, 356, 12, DIM, 400, 'center');
        scanlines();
    }

    function drawResult(now) {
        var b = battle, r = RESULT[b.result] || ['OVER', GREEN];
        if (now - bv.overAt < 900) return;                      // let the ending play first
        frameBox(60, 190, 480, 230, r[1]);
        say(r[0], 300, 244, 40, r[1], 'center');
        ctx.font = mono(14);
        wrap(b.text.toUpperCase(), 440).slice(0, 5).forEach(function (l, n) { say(l, 300, 280 + n * 20, 14, GREEN, 'center'); });
        arcadeButton('CONTINUE', null, 210, 366, 180, 40, true, r[1], endBattle);
    }

    // before the fight: which of yours goes in
    function drawPicker(now) {
        var b = battle, left = Math.max(0, Math.ceil((b.ms - (now - b.at)) / 1000));
        say('CHOOSE YOUR BYTEMON', 24, 44, 22, GREEN);
        say('0:' + (left < 10 ? '0' : '') + left, 576, 44, 18, left <= 5 ? RED : AMBER, 'right');
        fit('AGAINST ' + (b.kind === 'pvp' ? '' : 'A ') + b.foeName.toUpperCase(), 24, 68, 14, AMBER, 552);
        fit(b.kind === 'pvp' ? 'THE WINNER TAKES THE LOSER\'S BYTEMON, UNLESS IT\'S A BITCHU.' : 'LOSE, AND THE ONE YOU PICKED IS DELETED, UNLESS IT\'S BITCHU.', 24, 88, 12, DIM, 552);
        if (b.picked) {
            say('WAITING FOR ' + b.foeName.toUpperCase() + '...', 300, 300, 18, Math.floor(now / 400) % 2 ? GREEN : DIM, 'center');
            return;
        }
        monGrid(myMons, 104, null, function (m) { b.picked = true; send('mon:choose:' + m.id); });
    }

    // keys in a battle: 1 to 4 for moves, C to catch, R to run, Enter to carry on
    function battleKey(key) {
        var b = battle;
        if (!b) return false;
        if (b.phase === 'over') { if (key === 'Enter' || key === ' ') { if (Date.now() - bv.overAt > 900) endBattle(); return true; } return false; }
        if (b.phase === 'pick') {
            var n = parseInt(key, 10);
            if (!b.picked && n >= 1 && n <= 8 && myMons[monPage * 8 + n - 1]) { b.picked = true; send('mon:choose:' + myMons[monPage * 8 + n - 1].id); return true; }
            return false;
        }
        if (!b.yourTurn) return false;
        var k = key.toLowerCase();
        if (k >= '1' && k <= '9' && b.moves[+k - 1] && b.moves[+k - 1].ok) { b.yourTurn = false; send('mon:move:' + (+k - 1)); return true; }
        if (k === 'c' && b['catch']) { b.yourTurn = false; send('mon:catch'); return true; }
        if (k === 'r' && b.run) { b.yourTurn = false; send('mon:run'); return true; }
        return false;
    }

    var last = performance.now();
    function frame(now) {
        var dt = Math.min(0.1, (now - last) / 1000);
        last = now;
        hits = [];
        if (loaded < total) {
            ctx.fillStyle = '#20324a'; ctx.fillRect(0, 0, canvas.width, canvas.height);
            ctx.fillStyle = 'white'; ctx.font = '16px sans-serif';
            ctx.fillText('Loading ' + loaded + '/' + total + '...', 240, 300);
        } else if (state === 'game' && me) {
            drawGame(dt);
        } else {
            drawLogin();
        }
        requestAnimationFrame(frame);
    }
    requestAnimationFrame(frame);

    // ---- accounts (JBend's /api endpoints) ----
    function api(path, fields) {
        var body = Object.keys(fields || {}).map(function (k) { return encodeURIComponent(k) + '=' + encodeURIComponent(fields[k]); }).join('&');
        return fetch(apiBase + path, {
            method: fields ? 'POST' : 'GET', credentials: 'same-origin',
            headers: fields ? { 'Content-Type': 'application/x-www-form-urlencoded' } : {}, body: fields ? body : undefined
        }).then(function (r) { return r.json(); });
    }

    function whoAmI() {
        api('me').then(function (r) { sessionUser = r && r.user ? r.user : null; }).catch(function () { sessionUser = null; });
    }
    whoAmI();

    function play() {
        if (sessionUser) { connect('', ''); return; }
        if (!username || !password) { status = 'Enter a username and password, or play as a guest.'; return; }
        connect(username, password);
    }

    function register() {
        if (sessionUser) {
            api('logout', {}).then(function () { sessionUser = null; status = 'Logged out.'; });
            return;
        }
        if (!username || !password) { status = 'Type the name and password you want, then Register.'; return; }
        status = 'Creating account...';
        api('register', { username: username, password: password }).then(function (r) {
            if (r.ok) { sessionUser = r.user; status = 'Account created. Press Play Game.'; password = ''; }
            else status = r.message;
        }).catch(function () { status = 'Accounts are not available on this server.'; });
    }

    // ---- input ----
    function inside(b, x, y) { return x >= b[0] && y >= b[1] && x <= b[0] + b[2] && y <= b[1] + b[3]; }

    // the ByteMon buttons drawn this frame: the one drawn last is on top
    function clickHit(x, y) {
        for (var i = hits.length - 1; i >= 0; i--) {
            var h = hits[i];
            if (x >= h.x && y >= h.y && x <= h.x + h.w && y <= h.y + h.h) { h.act(); return true; }
        }
        return false;
    }

    // A click (or tap) on the canvas. 'click' rather than 'mousedown' so that a
    // tap on a phone counts as a user gesture, which is what lets it open the keyboard.
    canvas.addEventListener('click', function (e) {
        var r = canvas.getBoundingClientRect();
        var x = (e.clientX - r.left) * (canvas.width / r.width), y = (e.clientY - r.top) * (canvas.height / r.height);
        if (state === 'login') {
            if (waiting) return;
            if (inside(buttons.play, x, y)) { kbd.blur(); play(); }
            else if (inside(buttons.guest, x, y)) { kbd.blur(); connect('guest', ''); }
            else if (inside(buttons.register, x, y)) { kbd.blur(); register(); }
            else if (y > 120 && y < 165) typeInto(0);
            else if (y > 165 && y < 210) typeInto(1);
            else if (touch && !sessionUser && inside([150, 90, 300, 200], x, y)) typeInto(field);
        } else if (inside(buttons.logout, x, y)) {
            send('logoutgame');
        } else if (clickHit(x, y) || battle) {
            // a ByteMon button, or a battle going on: no walking
        } else if (me && x < PANEL_X) {
            // click to walk: the server finds the way and walks you there a tile per tick
            var camX = me.dx - HALF, camY = me.dy - HALF;
            var tx = Math.floor(camX + x / TILE), ty = Math.floor(camY + y / TILE);
            if (tx === me.x && ty === me.y) return;
            // a player close by: offer to battle them
            var near = Object.keys(others).filter(function (id) {
                var o = others[id];
                return o.x === tx && o.y === ty && Math.abs(o.x - me.x) <= 3 && Math.abs(o.y - me.y) <= 3 && !busy[id];
            })[0];
            if (near) { offer = { id: near, until: Date.now() + 6000 }; return; }
            offer = null;
            Object.keys(held).forEach(function (d) { press(d, false); });
            target = { x: tx, y: ty, at: Date.now() };
            send('walk:' + tx + ',' + ty);
        }
    });

    // ---- the phone keyboard, on the login screen ----
    // The hidden input holds the whole field, so backspace, autocorrect and
    // Android's keyboards (which don't send ordinary key events) all just work.
    function typeInto(f) {
        if (sessionUser) return;
        field = f;
        if (!touch) return;                 // a real keyboard types straight onto the canvas
        kbd.value = f === 0 ? username : password;
        kbd.setAttribute('enterkeyhint', f === 0 ? 'next' : 'go');
        kbd.focus();
    }

    kbd.addEventListener('input', function () {
        if (field === 0) {
            username = kbd.value.replace(/[^A-Za-z0-9_]/g, '').slice(0, 20);
            if (kbd.value !== username) kbd.value = username;
        } else {
            password = kbd.value.slice(0, 40);
            if (kbd.value !== password) kbd.value = password;
        }
    });

    kbd.addEventListener('keydown', function (e) {
        if (e.key !== 'Enter') return;
        e.preventDefault();
        e.stopPropagation();   // handled here; the window's key handler must not see it too
        if (field === 0) typeInto(1);
        else { kbd.blur(); play(); }
    });

    var DIRS = { arrowleft: 'left', arrowright: 'right', arrowup: 'up', arrowdown: 'down', a: 'left', d: 'right', w: 'up', s: 'down' };

    function press(dir, down) {
        if (state !== 'game') return;
        if (down && !held[dir]) { held[dir] = true; send('key:' + dir); }
        if (!down && held[dir]) { delete held[dir]; send('keyup:' + dir); }
    }

    window.addEventListener('keydown', function (e) {
        var key = e.key || '';
        if (document.activeElement === kbd) return;   // the phone keyboard, handled above
        if (state === 'game') {
            if (document.activeElement === chatInput) {
                if (key === 'Enter') {
                    var t = chatInput.value.trim();
                    if (t) send('chat:' + t);
                    chatInput.value = '';
                    chatInput.blur();
                } else if (key === 'Escape') chatInput.blur();
                return;
            }
            if (battle) {                   // 1 to 4, C, R and Enter play the battle; nothing walks
                if (battleKey(key)) { e.preventDefault(); return; }
                if (key === 'Enter') { chatInput.focus(); e.preventDefault(); }
                return;
            }
            if (key === 'Enter') { chatInput.focus(); e.preventDefault(); return; }
            if (key === 'Escape') { showMons = false; offer = null; return; }
            if (key.toLowerCase() === 'b') { showMons = !showMons; monPage = 0; return; }
            if (showMons) return;
            var dir = DIRS[key.toLowerCase()];
            if (dir) { e.preventDefault(); target = null; press(dir, true); }
            return;
        }
        if (waiting) return;
        if (key === 'Enter') {
            if (sessionUser || (field === 1 && password)) play();
            else field = 1 - field;
            return;
        }
        if (sessionUser) return;
        if (key === 'Tab') { field = 1 - field; e.preventDefault(); }
        else if (key === 'Backspace') {
            if (field === 0) username = username.slice(0, -1); else password = password.slice(0, -1);
            e.preventDefault();
        } else if (key.length === 1 && !e.ctrlKey && !e.metaKey) {
            if (field === 0 && username.length < 20 && /[A-Za-z0-9_]/.test(key)) username += key;
            if (field === 1 && password.length < 40) password += key;
            if (key === ' ') e.preventDefault();
        }
    });

    window.addEventListener('keyup', function (e) {
        var dir = DIRS[(e.key || '').toLowerCase()];
        if (dir) press(dir, false);
    });

    window.addEventListener('blur', function () {      // losing focus must not leave you walking forever
        Object.keys(held).forEach(function (d) { press(d, false); });
    });

    window.addEventListener('beforeunload', function () { send('logoutgame'); });
})();
