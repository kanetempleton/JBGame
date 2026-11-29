/*
    JBGame browser client.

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
            chat = [{ name: '', text: 'Welcome to JBGame, ' + me.name + '.' }, { name: '', text: touch ? 'Tap where you want to walk.' : 'Arrow keys or WASD to walk, or click where you want to go. Enter to chat.' }];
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
        ctx.fillStyle = 'white';
        ctx.font = '30px ' + FONT;
        ctx.textAlign = 'center';
        ctx.fillText('JBGame', 300, 46);
        ctx.textAlign = 'left';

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
    }

    // Phones: who and where you are at the top, the last few chat lines at the bottom, over the map.
    function drawOverlay() {
        ctx.fillStyle = 'rgba(0, 0, 0, 0.55)';
        ctx.fillRect(0, 0, PANEL_X, 34);
        ctx.fillStyle = 'white';
        ctx.font = '16px ' + FONT;
        ctx.fillText(me.name + '   (' + me.x + ', ' + me.y + ')   ' + online + ' online', 10, 23);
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

    var last = performance.now();
    function frame(now) {
        var dt = Math.min(0.1, (now - last) / 1000);
        last = now;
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
        } else if (me && x < PANEL_X) {
            // click to walk: the server finds the way and walks you there a tile per tick
            var camX = me.dx - HALF, camY = me.dy - HALF;
            var tx = Math.floor(camX + x / TILE), ty = Math.floor(camY + y / TILE);
            if (tx === me.x && ty === me.y) return;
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
            if (key === 'Enter') { chatInput.focus(); e.preventDefault(); return; }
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
