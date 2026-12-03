/*
 * Multiyomi novel plugin host prelude.
 *
 * Loaded first, before runtime.js: the bundled libraries (cheerio's entity
 * decoder, for example) call atob()/TextDecoder while they initialise, and
 * QuickJS has neither. Host functions (__host*) are defined from Kotlin.
 */
(function () {
  'use strict';
  var g = globalThis;

  // ---------- console ----------
  function toText(v) {
    if (typeof v === 'string') return v;
    if (v instanceof Error) return v.stack || String(v);
    try { return JSON.stringify(v); } catch (e) { return String(v); }
  }
  function logger(level) {
    return function () {
      __hostLog(level, Array.prototype.map.call(arguments, toText).join(' '));
    };
  }
  g.console = {
    log: logger('log'), info: logger('info'), warn: logger('warn'),
    error: logger('error'), debug: logger('debug'),
  };

  // ---------- timers ----------
  var timerSeq = 0;
  var cancelled = {};
  g.setTimeout = function (fn, ms) {
    var id = ++timerSeq;
    var args = Array.prototype.slice.call(arguments, 2);
    __hostSleep(Number(ms) || 0).then(function () {
      if (!cancelled[id]) fn.apply(null, args);
      delete cancelled[id];
    });
    return id;
  };
  g.clearTimeout = function (id) { cancelled[id] = true; };

  // ---------- UTF-8 + base64 ----------
  function utf8Encode(str) {
    str = String(str == null ? '' : str);
    var out = [];
    for (var i = 0; i < str.length; i++) {
      var c = str.codePointAt(i);
      if (c > 0xffff) i++;
      if (c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 63));
      else if (c < 0x10000) out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
      else out.push(0xf0 | (c >> 18), 0x80 | ((c >> 12) & 63), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
    }
    return new Uint8Array(out);
  }
  function utf8Decode(bytes) {
    var b = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    var out = '';
    for (var i = 0; i < b.length;) {
      var c = b[i++], cp;
      if (c < 0x80) cp = c;
      else if (c < 0xe0) cp = ((c & 31) << 6) | (b[i++] & 63);
      else if (c < 0xf0) cp = ((c & 15) << 12) | ((b[i++] & 63) << 6) | (b[i++] & 63);
      else cp = ((c & 7) << 18) | ((b[i++] & 63) << 12) | ((b[i++] & 63) << 6) | (b[i++] & 63);
      out += String.fromCodePoint(cp);
    }
    return out;
  }
  if (typeof g.TextEncoder === 'undefined') {
    g.TextEncoder = function TextEncoder() {};
    g.TextEncoder.prototype.encode = utf8Encode;
  }
  if (typeof g.TextDecoder === 'undefined') {
    g.TextDecoder = function TextDecoder() {};
    g.TextDecoder.prototype.decode = function (b) { return b ? utf8Decode(b) : ''; };
  }

  var B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  function bytesToB64(bytes) {
    var out = '';
    for (var i = 0; i < bytes.length; i += 3) {
      var n = (bytes[i] << 16) | ((bytes[i + 1] || 0) << 8) | (bytes[i + 2] || 0);
      out += B64[(n >> 18) & 63] + B64[(n >> 12) & 63] +
        (i + 1 < bytes.length ? B64[(n >> 6) & 63] : '=') +
        (i + 2 < bytes.length ? B64[n & 63] : '=');
    }
    return out;
  }
  function b64ToBytes(str) {
    str = String(str).replace(/[^A-Za-z0-9+/]/g, '');
    var out = [];
    for (var i = 0; i < str.length; i += 4) {
      var n = (B64.indexOf(str[i]) << 18) | (B64.indexOf(str[i + 1]) << 12) |
        ((B64.indexOf(str[i + 2]) & 63) << 6) | (B64.indexOf(str[i + 3]) & 63);
      out.push((n >> 16) & 255);
      if (i + 2 < str.length) out.push((n >> 8) & 255);
      if (i + 3 < str.length) out.push(n & 255);
    }
    return new Uint8Array(out);
  }
  if (typeof g.btoa === 'undefined') {
    g.btoa = function (s) {
      var b = new Uint8Array(String(s).length);
      for (var i = 0; i < b.length; i++) b[i] = String(s).charCodeAt(i) & 255;
      return bytesToB64(b);
    };
  }
  if (typeof g.atob === 'undefined') {
    g.atob = function (s) {
      var b = b64ToBytes(s), out = '';
      for (var i = 0; i < b.length; i++) out += String.fromCharCode(b[i]);
      return out;
    };
  }

  g.__bytes = {
    utf8Encode: utf8Encode,
    utf8Decode: utf8Decode,
    bytesToB64: bytesToB64,
    b64ToBytes: b64ToBytes,
  };
})();
