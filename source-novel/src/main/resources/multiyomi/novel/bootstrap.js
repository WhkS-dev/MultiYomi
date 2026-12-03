/*
 * Multiyomi novel plugin host bootstrap.
 *
 * Runs once per QuickJS instance, after prelude.js and runtime.js. It provides
 * the web APIs LNReader-format plugins rely on (URL, Headers, FormData, fetch)
 * plus the `@libs/*` modules and a CommonJS `require()`. Host functions (__host*) are defined from Kotlin.
 */
(function () {
  'use strict';
  var g = globalThis;
  var rt = g.__runtime || {};

  var bytes = g.__bytes;
  var utf8Encode = bytes.utf8Encode;
  var utf8Decode = bytes.utf8Decode;
  var bytesToB64 = bytes.bytesToB64;
  var b64ToBytes = bytes.b64ToBytes;

  // ---------- URLSearchParams / URL ----------
  function enc(s) { return encodeURIComponent(s).replace(/%20/g, '+'); }
  function dec(s) { return decodeURIComponent(String(s).replace(/\+/g, ' ')); }

  function URLSearchParams(init) {
    this._p = [];
    this._onChange = null;
    if (init == null) return;
    if (typeof init === 'string') {
      var q = init.charAt(0) === '?' ? init.slice(1) : init;
      if (q) {
        var parts = q.split('&');
        for (var i = 0; i < parts.length; i++) {
          if (!parts[i]) continue;
          var eq = parts[i].indexOf('=');
          this._p.push(eq < 0 ? [dec(parts[i]), ''] : [dec(parts[i].slice(0, eq)), dec(parts[i].slice(eq + 1))]);
        }
      }
    } else if (init instanceof URLSearchParams) {
      this._p = init._p.map(function (e) { return [e[0], e[1]]; });
    } else if (Array.isArray(init)) {
      this._p = init.map(function (e) { return [String(e[0]), String(e[1])]; });
    } else if (typeof init === 'object') {
      for (var k in init) if (Object.prototype.hasOwnProperty.call(init, k)) this._p.push([k, String(init[k])]);
    }
  }
  URLSearchParams.prototype._changed = function () { if (this._onChange) this._onChange(this.toString()); };
  URLSearchParams.prototype.append = function (k, v) { this._p.push([String(k), String(v)]); this._changed(); };
  URLSearchParams.prototype.set = function (k, v) {
    k = String(k);
    var found = false;
    this._p = this._p.filter(function (e) {
      if (e[0] !== k) return true;
      if (found) return false;
      found = true;
      e[1] = String(v);
      return true;
    });
    if (!found) this._p.push([k, String(v)]);
    this._changed();
  };
  URLSearchParams.prototype.get = function (k) {
    var e = this._p.find(function (e) { return e[0] === String(k); });
    return e ? e[1] : null;
  };
  URLSearchParams.prototype.getAll = function (k) {
    return this._p.filter(function (e) { return e[0] === String(k); }).map(function (e) { return e[1]; });
  };
  URLSearchParams.prototype.has = function (k) { return this.get(k) !== null; };
  URLSearchParams.prototype.delete = function (k) {
    this._p = this._p.filter(function (e) { return e[0] !== String(k); }); this._changed();
  };
  URLSearchParams.prototype.forEach = function (cb, self) {
    var that = this;
    this._p.forEach(function (e) { cb.call(self, e[1], e[0], that); });
  };
  URLSearchParams.prototype.entries = function () { return this._p.map(function (e) { return [e[0], e[1]]; })[Symbol.iterator](); };
  URLSearchParams.prototype.keys = function () { return this._p.map(function (e) { return e[0]; })[Symbol.iterator](); };
  URLSearchParams.prototype.values = function () { return this._p.map(function (e) { return e[1]; })[Symbol.iterator](); };
  URLSearchParams.prototype[Symbol.iterator] = URLSearchParams.prototype.entries;
  URLSearchParams.prototype.toString = function () {
    return this._p.map(function (e) { return enc(e[0]) + '=' + enc(e[1]); }).join('&');
  };
  g.URLSearchParams = URLSearchParams;

  var URL_RE = /^([a-zA-Z][a-zA-Z0-9+.-]*:)\/\/(?:([^:@\/?#]*)(?::([^@\/?#]*))?@)?([^:\/?#]*)(?::(\d+))?([^?#]*)(\?[^#]*)?(#.*)?$/;

  function normalizePath(path) {
    var out = [];
    var segs = path.split('/');
    for (var i = 0; i < segs.length; i++) {
      var s = segs[i];
      if (s === '..') { if (out.length > 1) out.pop(); }
      else if (s !== '.') out.push(s);
    }
    if (segs[segs.length - 1] === '.' || segs[segs.length - 1] === '..') out.push('');
    var joined = out.join('/');
    return joined.charAt(0) === '/' ? joined : '/' + joined;
  }

  function resolveRef(ref, base) {
    if (/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(ref)) return ref;
    var b = new URL(base);
    if (ref.indexOf('//') === 0) return b.protocol + ref;
    if (ref === '') return b.origin + b.pathname + b.search;
    if (ref.charAt(0) === '#') return b.origin + b.pathname + b.search + ref;
    if (ref.charAt(0) === '?') return b.origin + b.pathname + ref;
    if (ref.charAt(0) === '/') return b.origin + ref;
    var dir = b.pathname.slice(0, b.pathname.lastIndexOf('/') + 1);
    return b.origin + dir + ref;
  }

  function URL(url, base) {
    url = String(url).trim();
    if (base !== undefined && base !== null) url = resolveRef(url, String(base));
    var m = URL_RE.exec(url);
    if (!m) throw new TypeError('Invalid URL: ' + url);
    this.protocol = m[1].toLowerCase();
    this.username = m[2] || '';
    this.password = m[3] || '';
    this.hostname = (m[4] || '').toLowerCase();
    this.port = m[5] || '';
    this.pathname = normalizePath(m[6] || '/');
    this.hash = m[8] && m[8] !== '#' ? m[8] : '';
    this._search = m[7] && m[7] !== '?' ? m[7] : '';
    var self = this;
    this.searchParams = new URLSearchParams(this._search);
    this.searchParams._onChange = function (q) { self._search = q ? '?' + q : ''; };
  }
  Object.defineProperties(URL.prototype, {
    host: { get: function () { return this.hostname + (this.port ? ':' + this.port : ''); } },
    origin: { get: function () { return this.protocol + '//' + this.host; } },
    search: {
      get: function () { return this._search; },
      set: function (v) {
        v = String(v);
        this._search = v && v !== '?' ? (v.charAt(0) === '?' ? v : '?' + v) : '';
        var self = this;
        this.searchParams = new URLSearchParams(this._search);
        this.searchParams._onChange = function (q) { self._search = q ? '?' + q : ''; };
      },
    },
    href: {
      get: function () {
        var auth = this.username ? this.username + (this.password ? ':' + this.password : '') + '@' : '';
        return this.protocol + '//' + auth + this.host + this.pathname + this._search + this.hash;
      },
    },
  });
  URL.prototype.toString = function () { return this.href; };
  URL.prototype.toJSON = function () { return this.href; };
  g.URL = URL;

  // ---------- Headers / FormData / Response ----------
  function Headers(init) {
    this._m = {};
    if (!init) return;
    var self = this;
    if (init instanceof Headers) init.forEach(function (v, k) { self.append(k, v); });
    else if (Array.isArray(init)) init.forEach(function (e) { self.append(e[0], e[1]); });
    else for (var k in init) {
      if (Object.prototype.hasOwnProperty.call(init, k) && init[k] !== undefined) this.append(k, init[k]);
    }
  }
  Headers.prototype.append = function (k, v) {
    k = String(k).toLowerCase();
    this._m[k] = this._m[k] !== undefined ? this._m[k] + ', ' + String(v) : String(v);
  };
  Headers.prototype.set = function (k, v) { this._m[String(k).toLowerCase()] = String(v); };
  Headers.prototype.get = function (k) {
    var v = this._m[String(k).toLowerCase()];
    return v === undefined ? null : v;
  };
  Headers.prototype.has = function (k) { return this._m[String(k).toLowerCase()] !== undefined; };
  Headers.prototype.delete = function (k) { delete this._m[String(k).toLowerCase()]; };
  Headers.prototype.forEach = function (cb, self) {
    for (var k in this._m) cb.call(self, this._m[k], k, this);
  };
  Headers.prototype.entries = function () {
    var m = this._m;
    return Object.keys(m).map(function (k) { return [k, m[k]]; })[Symbol.iterator]();
  };
  Headers.prototype.keys = function () { return Object.keys(this._m)[Symbol.iterator](); };
  Headers.prototype.values = function () {
    var m = this._m;
    return Object.keys(m).map(function (k) { return m[k]; })[Symbol.iterator]();
  };
  Headers.prototype[Symbol.iterator] = Headers.prototype.entries;
  g.Headers = Headers;

  function FormData() { this._e = []; }
  FormData.prototype.append = function (k, v) { this._e.push([String(k), String(v)]); };
  FormData.prototype.set = function (k, v) { this.delete(k); this.append(k, v); };
  FormData.prototype.get = function (k) {
    var e = this._e.find(function (e) { return e[0] === String(k); });
    return e ? e[1] : null;
  };
  FormData.prototype.getAll = function (k) {
    return this._e.filter(function (e) { return e[0] === String(k); }).map(function (e) { return e[1]; });
  };
  FormData.prototype.has = function (k) { return this.get(k) !== null; };
  FormData.prototype.delete = function (k) { this._e = this._e.filter(function (e) { return e[0] !== String(k); }); };
  FormData.prototype.entries = function () { return this._e.slice()[Symbol.iterator](); };
  FormData.prototype[Symbol.iterator] = FormData.prototype.entries;
  g.FormData = FormData;

  function Response(r) {
    this.status = r.status;
    this.statusText = r.statusText || '';
    this.ok = r.status >= 200 && r.status < 300;
    this.url = r.url;
    this.redirected = !!r.redirected;
    this.type = 'basic';
    this.headers = new Headers(r.headers || {});
    this._body = r.body == null ? '' : r.body;
    this._base64 = !!r.base64;
    this.bodyUsed = false;
  }
  Response.prototype.text = function () {
    this.bodyUsed = true;
    return Promise.resolve(this._base64 ? utf8Decode(b64ToBytes(this._body)) : this._body);
  };
  Response.prototype.json = function () { return this.text().then(JSON.parse); };
  Response.prototype.arrayBuffer = function () {
    this.bodyUsed = true;
    var bytes = this._base64 ? b64ToBytes(this._body) : utf8Encode(this._body);
    return Promise.resolve(bytes.buffer);
  };
  Response.prototype.clone = function () {
    var c = Object.create(Response.prototype);
    for (var k in this) if (Object.prototype.hasOwnProperty.call(this, k)) c[k] = this[k];
    c.headers = new Headers(this.headers);
    return c;
  };
  g.Response = Response;

  // ---------- fetch (bridged to OkHttp in Kotlin) ----------
  function buildRequest(url, init, opts) {
    init = init || {};
    opts = opts || {};
    var headers = {};
    if (init.headers) new Headers(init.headers).forEach(function (v, k) { headers[k] = v; });
    var req = {
      url: url instanceof URL ? url.href : String(url),
      method: String(init.method || 'GET').toUpperCase(),
      headers: headers,
      responseType: opts.responseType || 'text',
      encoding: opts.encoding || null,
      bodyType: null,
      body: null,
      form: null,
    };
    var body = init.body;
    if (body != null) {
      if (body instanceof FormData) {
        req.bodyType = 'multipart';
        req.form = body._e;
      } else if (body instanceof URLSearchParams) {
        req.bodyType = 'text';
        req.body = body.toString();
        if (!headers['content-type']) headers['content-type'] = 'application/x-www-form-urlencoded;charset=UTF-8';
      } else if (typeof body === 'string') {
        req.bodyType = 'text';
        req.body = body;
      } else if (body instanceof ArrayBuffer || ArrayBuffer.isView(body)) {
        req.bodyType = 'base64';
        req.body = bytesToB64(new Uint8Array(body.buffer ? body.buffer : body));
      } else {
        req.bodyType = 'text';
        req.body = JSON.stringify(body);
      }
    }
    return req;
  }
  function hostFetch(url, init, opts) {
    return __hostFetch(JSON.stringify(buildRequest(url, init, opts))).then(function (s) {
      return new Response(JSON.parse(s));
    });
  }
  g.fetch = function (url, init) { return hostFetch(url, init); };

  var DEFAULT_HEADERS = {
    'Connection': 'keep-alive',
    'Accept': '*/*',
    'Accept-Language': '*',
    'Sec-Fetch-Mode': 'cors',
  };
  function withDefaults(init) {
    init = Object.assign({}, init || {});
    var h = new Headers(DEFAULT_HEADERS);
    if (init.headers) new Headers(init.headers).forEach(function (v, k) { h.set(k, v); });
    init.headers = h;
    return init;
  }

  var libFetch = {
    fetchApi: function (url, init) { return hostFetch(url, withDefaults(init)); },
    fetchText: function (url, init, encoding) {
      return hostFetch(url, withDefaults(init), { encoding: encoding })
        .then(function (r) { return r.ok ? r.text() : ''; })
        .catch(function () { return ''; });
    },
    fetchFile: function (url, init) {
      return hostFetch(url, withDefaults(init), { responseType: 'base64' })
        .then(function (r) { return r.ok ? r._body : ''; })
        .catch(function () { return ''; });
    },
    fetchProto: function () { return Promise.reject(new Error('fetchProto is not supported by Multiyomi yet')); },
    fetchViaWebview: function () { return Promise.reject(new Error('fetchViaWebview is not supported by Multiyomi yet')); },
  };

  // ---------- @libs constants ----------
  var NovelStatus = {
    Unknown: 'Unknown', Ongoing: 'Ongoing', Completed: 'Completed', Licensed: 'Licensed',
    PublishingFinished: 'Publishing Finished', Cancelled: 'Cancelled', OnHiatus: 'On Hiatus',
    STUB: 'STUB', Inactive: 'Inactive',
  };
  var FilterTypes = {
    TextInput: 'Text', Picker: 'Picker', CheckboxGroup: 'Checkbox', Switch: 'Switch',
    ExcludableCheckboxGroup: 'XCheckbox', MultiText: 'MultiText',
  };

  // ---------- @libs/pluginError ----------
  var PluginError = {
    Captcha: 'Captcha check, open in WebView',
    Cloudflare: 'Cloudflare is blocking requests, try again later',
    RateLimited: 'Too many requests (429), try again later',
    NotFound: 'Content not found (404)',
    NovelNotFound: 'Novel not found (404)',
    ChapterNotFound: 'Chapter not found (404)',
    AuthRequired: 'Login required, open in WebView',
    EmptyContent: 'No readable content found',
    InvalidResponse: 'Invalid response from source',
    NetworkError: 'Could not reach the site, try opening it in WebView',
  };
  function createPluginError(code, options) {
    var message = PluginError[code] || String(code);
    var err = new Error(options && options.message ? options.message : message);
    err.code = code;
    err.isPluginError = true;
    if (options) for (var k in options) if (k !== 'message') err[k] = options[k];
    return err;
  }
  function isChallengeHtml(html) {
    html = String(html || '');
    return /cf-chl|challenge-platform|Just a moment\.\.\.|cf_chl_opt|Attention Required!/i.test(html);
  }
  var pluginErrorLib = {
    PluginError: PluginError,
    createPluginError: createPluginError,
    httpError: function (status, options) {
      var code = status === 404 ? 'NotFound' : status === 429 ? 'RateLimited' : status === 403 ? 'Cloudflare' : 'InvalidResponse';
      return createPluginError(code, Object.assign({ status: status }, options || {}));
    },
    checkResponse: function (res, options) {
      if (!res.ok) throw pluginErrorLib.httpError(res.status, options);
      return res;
    },
    isChallengeHtml: isChallengeHtml,
    assertNoChallenge: function (html) {
      if (isChallengeHtml(html)) throw createPluginError('Cloudflare');
      return html;
    },
    isPluginError: function (e) { return !!(e && e.isPluginError); },
  };

  // ---------- @libs/storage (per plugin, persisted by the host) ----------
  var storage = {
    set: function (key, value, expires) {
      var item = { created: Date.now(), value: value, expires: expires instanceof Date ? expires.getTime() : expires };
      __storageSet(String(key), JSON.stringify(item));
    },
    get: function (key, raw) {
      var s = __storageGet(String(key));
      if (s === null || s === undefined) return undefined;
      var item = JSON.parse(s);
      if (item.expires && Date.now() > item.expires) { __storageDelete(String(key)); return undefined; }
      return raw ? item : item.value;
    },
    getAllKeys: function () { return JSON.parse(__storageKeys()); },
    delete: function (key) { __storageDelete(String(key)); },
    clearAll: function () { storage.getAllKeys().forEach(function (k) { __storageDelete(k); }); },
  };
  var webStorage = { get: function () { return {}; } };

  function isUrlAbsolute(url) {
    return typeof url === 'string' && /^(?:[a-zA-Z][a-zA-Z0-9+.-]*:)?\/\//.test(url);
  }

  // ---------- require() ----------
  var modules = {
    '@libs/fetch': libFetch,
    '@libs/novelStatus': { NovelStatus: NovelStatus },
    '@libs/filterInputs': { FilterTypes: FilterTypes },
    '@libs/storage': { storage: storage, localStorage: webStorage, sessionStorage: webStorage },
    '@libs/isAbsoluteUrl': { isUrlAbsolute: isUrlAbsolute },
    '@libs/defaultCover': { defaultCover: '' },
    '@libs/pluginError': pluginErrorLib,
    '@libs/aes': rt.aes,
    'cheerio': rt.cheerio,
    'htmlparser2': rt.htmlparser2,
    'domhandler': rt.domhandler,
    'dayjs': rt.dayjs,
  };
  g.require = function (name) {
    var m = modules[name];
    if (m) return m;
    if (name in modules) {
      throw new Error('Multiyomi: "' + name + '" needs runtime.js, run `npm run build` in source-novel/js');
    }
    throw new Error('Multiyomi: module "' + name + '" is not available to plugins');
  };
})();
