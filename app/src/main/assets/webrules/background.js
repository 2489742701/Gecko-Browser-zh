/*
 * Site rules engine. Decides before a request is sent, so blocked scripts, frames and images
 * are never downloaded, parsed or run (instead of being hidden once the page has loaded).
 *
 * The app sends the lite level and the rules (rules/site-rules.json) over a native port;
 * requests made before they arrive wait for them, at most 3 seconds.
 */
'use strict';

var level = 0;
var hosts = new Map();        // host -> lowest level that blocks it
var embeds = [];              // [{re, name}]
var maxImageBytes = 0;
var siteRules = new Map();    // domain -> [{block: [re], allow: [re]}]
var siteCache = new Map();    // page host -> matching site rules
var ownBlocks = [];           // the user's own patterns
var allowedFrames = new Map(); // embeds the user tapped -> page they are on
var fullSites = new Set();    // sites the user wants loaded completely
var plainSites = new Set();   // sites the user wants without scripts, at any level
var noScript = new Set();     // domains whose pages work without their scripts
var registered = [];
var ready = false;
var waiting = [];

function setReady() {
  ready = true;
  waiting.splice(0).forEach(function (go) { go(); });
}
setTimeout(setReady, 3000);

/** "host/path" with * wildcards -> RegExp for the full URL; subdomains included. */
function toRegExp(pattern) {
  var p = String(pattern).trim().replace(/^[a-z]+:\/\//i, '').replace(/^\*\./, '');
  if (!p) {
    return null;
  }
  var source = p.replace(/[.+?^${}()|[\]\\]/g, '\\$&').replace(/\*/g, '.*');
  return new RegExp('^[a-z]+://([^/?#]*\\.)?' + source + (p.indexOf('/') < 0 ? '(?=[:/?#]|$)' : ''), 'i');
}

function patterns(list) {
  return (Array.isArray(list) ? list : []).map(toRegExp).filter(Boolean);
}

function hostOf(url) {
  var m = /^[a-z]+:\/\/(?:[^\/?#@]*@)?([^\/?#:]+)/i.exec(url || '');
  return m ? m[1].toLowerCase() : '';
}

/** example.com / example.co.uk: good enough to tell "same site" from third parties. */
function siteOf(host) {
  var parts = host.split('.');
  var n = parts.length;
  if (n <= 2 || /^[\d.]+$/.test(host)) {
    return host;
  }
  var secondLevel = parts[n - 1].length === 2 && /^(co|com|net|org|gov|edu|ac|or|ne|go)$/.test(parts[n - 2]);
  return parts.slice(secondLevel ? -3 : -2).join('.');
}

/** Calls f with the host and each parent domain until f returns something. */
function eachDomain(host, f) {
  for (var h = host; h; ) {
    var result = f(h);
    if (result !== undefined) {
      return result;
    }
    var dot = h.indexOf('.');
    h = dot < 0 ? '' : h.slice(dot + 1);
  }
  return undefined;
}

function inSet(set, host) {
  return set.size > 0 && eachDomain(host, function (d) {
    return set.has(d) || undefined;
  }) === true;
}

function runsWithoutScripts(host) {
  return inSet(plainSites, host) || (inSet(noScript, host) && !inSet(fullSites, host));
}

function rulesFor(pageHost) {
  var found = siteCache.get(pageHost);
  if (!found) {
    found = [];
    eachDomain(pageHost, function (d) {
      (siteRules.get(d) || []).forEach(function (rule) { found.push(rule); });
    });
    if (siteCache.size > 200) {
      siteCache.clear();
    }
    siteCache.set(pageHost, found);
  }
  return found;
}

function matches(list, url) {
  for (var i = 0; i < list.length; i++) {
    if (list[i].test(url)) {
      return true;
    }
  }
  return false;
}

function decide(details) {
  var url = details.url;
  var page = details.documentUrl || details.originUrl || '';
  var pageHost = hostOf(page);
  var rules = rulesFor(pageHost);
  for (var i = 0; i < rules.length; i++) {
    if (matches(rules[i].allow, url)) {
      return {};
    }
  }
  if (matches(ownBlocks, url)) {
    return {cancel: true};
  }
  if (details.type === 'script' && runsWithoutScripts(pageHost)) {
    return {cancel: true};
  }
  if (inSet(fullSites, pageHost)) {
    return {};
  }
  for (i = 0; i < rules.length; i++) {
    if (matches(rules[i].block, url)) {
      return {cancel: true};
    }
  }
  if (!level) {
    return {};
  }
  var host = hostOf(url);
  if (!pageHost || siteOf(host) === siteOf(pageHost)) {
    return {};
  }
  var blockedFrom = eachDomain(host, function (d) { return hosts.get(d); });
  if (blockedFrom !== undefined && blockedFrom <= level) {
    return {cancel: true};
  }
  if (level >= 3 && details.type === 'sub_frame' && !allowedFrames.has(url)) {
    for (i = 0; i < embeds.length; i++) {
      if (embeds[i].re.test(url)) {
        return {redirectUrl: browser.runtime.getURL('embed.html') + '?n='
            + encodeURIComponent(embeds[i].name) + '&u=' + encodeURIComponent(url)
            + '&p=' + encodeURIComponent(page)};
      }
    }
  }
  return {};
}

var SUBRESOURCES = ['sub_frame', 'stylesheet', 'script', 'image', 'imageset', 'font', 'object',
  'xmlhttprequest', 'ping', 'beacon', 'media', 'websocket', 'csp_report', 'other'];

browser.webRequest.onBeforeRequest.addListener(function (details) {
  if (ready) {
    return decide(details);
  }
  return new Promise(function (resolve) {
    waiting.push(function () { resolve(decide(details)); });
  });
}, {urls: ['<all_urls>'], types: SUBRESOURCES}, ['blocking']);

/* Extra lite: skip huge images, and tell servers that data is precious. */
function imageHeaders(details) {
  for (var i = 0; i < details.responseHeaders.length; i++) {
    var h = details.responseHeaders[i];
    if (h.name.toLowerCase() === 'content-length' && +h.value > maxImageBytes) {
      return {cancel: true};
    }
  }
  return {};
}

/** Pages that are fine as plain HTML: inline scripts must not run either. */
function withoutScripts(details) {
  if (!runsWithoutScripts(hostOf(details.url))) {
    return {};
  }
  details.responseHeaders.push({name: 'Content-Security-Policy', value: "script-src 'none'"});
  return {responseHeaders: details.responseHeaders};
}

function saveData(details) {
  if (allowedFrames.has(details.url)) {
    // The frame now loads from our "tap to load" box; embeds want to know the real page.
    var origin = /^https?:\/\/[^\/]+/i.exec(allowedFrames.get(details.url));
    if (origin) {
      details.requestHeaders = details.requestHeaders.filter(function (h) {
        return h.name.toLowerCase() !== 'referer';
      });
      details.requestHeaders.push({name: 'Referer', value: origin[0] + '/'});
    }
  }
  details.requestHeaders.push({name: 'Save-Data', value: 'on'});
  return {requestHeaders: details.requestHeaders};
}

function toggle(event, listener, on, filter, extra) {
  if (event.hasListener(listener) !== on) {
    if (on) {
      event.addListener(listener, filter, extra);
    } else {
      event.removeListener(listener);
    }
  }
}

function applyPageRules(sites) {
  registered.splice(0).forEach(function (p) {
    p.then(function (r) { r.unregister(); }, function () {});
  });
  var except = [];
  fullSites.forEach(function (d) { except.push('*://*.' + d + '/*'); });
  sites.forEach(function (site) {
    if (!(site.css || site.flatIcons) || !browser.contentScripts) {
      return;
    }
    var script = {
      matches: site.match.map(function (d) { return '*://*.' + d + '/*'; }),
      allFrames: true
    };
    if (except.length) {
      script.excludeMatches = except;
    }
    if (site.css) {
      registered.push(browser.contentScripts.register(Object.assign({
        css: [{code: String(site.css)}], runAt: 'document_start'}, script)));
    }
    if (site.flatIcons) {
      registered.push(browser.contentScripts.register(Object.assign({
        js: [{file: 'icons.js'}], runAt: 'document_end'}, script)));
    }
  });
}

function configure(config) {
  var rules = {};
  try {
    rules = JSON.parse(config.rules);
  } catch (e) {
    console.error('Site rules are not valid JSON', e);
  }
  level = config.level | 0;
  hosts.clear();
  siteRules.clear();
  siteCache.clear();
  Object.keys(rules.hosts || {}).forEach(function (l) {
    rules.hosts[l].forEach(function (h) { hosts.set(h, +l); });
  });
  embeds = (rules.embeds || []).map(function (e) { return {re: toRegExp(e[0]), name: e[1]}; });
  maxImageBytes = (rules.maxImageKB | 0) * 1024;
  fullSites = new Set(config.full || []);
  plainSites = new Set(config.plain || []);
  noScript = new Set();
  ownBlocks = patterns(String(config.own || '').split('\n'));
  var active = (rules.sites || []).filter(function (s) {
    return Array.isArray(s.match) && (s.level | 0) <= level;
  });
  active.forEach(function (site) {
    var compiled = {block: patterns(site.block), allow: patterns(site.allow)};
    site.match.forEach(function (d) {
      if (site.noScript) {
        noScript.add(d);
      }
      siteRules.set(d, (siteRules.get(d) || []).concat(compiled));
    });
  });
  applyPageRules(active);
  toggle(browser.webRequest.onHeadersReceived, withoutScripts, noScript.size + plainSites.size > 0,
      {urls: ['<all_urls>'], types: ['main_frame']}, ['blocking', 'responseHeaders']);
  toggle(browser.webRequest.onHeadersReceived, imageHeaders, level >= 3 && maxImageBytes > 0,
      {urls: ['<all_urls>'], types: ['image', 'imageset']}, ['blocking', 'responseHeaders']);
  toggle(browser.webRequest.onBeforeSendHeaders, saveData, level >= 3,
      {urls: ['<all_urls>'], types: ['main_frame', 'sub_frame', 'image', 'imageset']},
      ['blocking', 'requestHeaders']);
  setReady();
}

browser.runtime.onMessage.addListener(function (message) {
  if (message && message.load) {
    allowedFrames.set(message.load, message.page || '');
    return Promise.resolve(true);
  }
  return undefined;
});

function connect() {
  var port = browser.runtime.connectNative('browser');
  port.onMessage.addListener(configure);
  port.onDisconnect.addListener(function () { setTimeout(connect, 1000); });
}
connect();
