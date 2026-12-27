/*
 * Watches for playing videos and reports them to the app, which shows its native "Player"
 * button. Nothing is added to the page.
 */
(function () {
  'use strict';
  var port = null;
  var current = null;

  function worthIt(v) {
    if (!v || v.tagName !== 'VIDEO' || (v.loop && v.muted)) {
      return false;
    }
    if (isFinite(v.duration) && v.duration > 0 && v.duration < 20) {
      return false; // clips and previews
    }
    var r = v.getBoundingClientRect();
    return r.width >= 120 && r.height >= 68;
  }

  /** Addresses the phone's player could open: the file itself or the page's playlists. */
  function sources(v) {
    var file = v.currentSrc || v.src;
    if (/^https?:/i.test(file)) {
      return Promise.resolve([file]);
    }
    return browser.runtime.sendMessage('playlists').then(function (list) {
      return list || [];
    }, function () { return []; });
  }

  function connect() {
    if (!port) {
      port = browser.runtime.connectNative('browser');
      port.onDisconnect.addListener(function () { port = null; });
      port.onMessage.addListener(function (message) {
        if (message.type === 'open' && current) {
          var v = current;
          v.pause();
          sources(v).then(function (urls) { send('open', v, urls); });
        }
      });
    }
    return port;
  }

  function send(type, v, urls) {
    connect().postMessage({
      type: type,
      urls: urls,
      page: location.href,
      title: document.title || '',
      position: Math.floor((isFinite(v.currentTime) ? v.currentTime : 0) * 1000)
    });
  }

  function report(v, retry) {
    if (!worthIt(v)) {
      return;
    }
    current = v;
    sources(v).then(function (urls) {
      if (urls.length) {
        send('playing', v, urls);
      } else if (retry) {
        setTimeout(function () {
          if (!v.paused) {
            report(v, false);
          }
        }, 3000);
      }
    });
  }

  document.addEventListener('playing', function (e) { report(e.target, true); }, true);
  // Stuck loading (slow phone, format Gecko cannot handle): offer the player anyway.
  document.addEventListener('play', function (e) {
    var v = e.target;
    setTimeout(function () {
      if (v !== current && !v.paused) {
        report(v, true);
      }
    }, 4000);
  }, true);

  // Gecko cannot decode it: the phone's player, or another app, still might.
  document.addEventListener('error', function (e) {
    var v = e.target;
    if (v && v.tagName === 'SOURCE') {
      v = v.parentElement;
    }
    if (v && v.tagName === 'VIDEO' && (v.error || v.networkState === 3)) {
      report(v, false);
    }
  }, true);

  ['pause', 'ended', 'emptied'].forEach(function (type) {
    document.addEventListener(type, function (e) {
      if (e.target === current && port) {
        port.postMessage({type: 'stopped'});
      }
    }, true);
  });
})();
