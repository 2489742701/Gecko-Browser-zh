/*
 * Remembers the HLS playlists each tab requested. Players built on MediaSource show a
 * blob: address the phone's player cannot open; the playlist behind it can be opened.
 */
'use strict';

var MAX_PER_TAB = 12;
var playlists = new Map(); // tab id -> [{url, page}]

browser.webRequest.onBeforeRequest.addListener(function (details) {
  playlists.delete(details.tabId);
}, {urls: ['<all_urls>'], types: ['main_frame']});

function isPlaylist(details) {
  if (/\.m3u8(?:[?#]|$)/i.test(details.url)) {
    return true;
  }
  return details.responseHeaders.some(function (h) {
    return h.name.toLowerCase() === 'content-type' && /mpegurl/i.test(h.value || '');
  });
}

browser.webRequest.onHeadersReceived.addListener(function (details) {
  if (details.statusCode >= 400 || !isPlaylist(details)) {
    return;
  }
  var list = playlists.get(details.tabId) || [];
  list = list.filter(function (p) { return p.url !== details.url; });
  list.push({url: details.url, page: details.documentUrl || details.originUrl || ''});
  playlists.set(details.tabId, list.slice(-MAX_PER_TAB));
}, {urls: ['<all_urls>'], types: ['xmlhttprequest', 'media', 'other']}, ['responseHeaders']);

/** Playlists for the asking frame, newest first; the whole tab's when it has none itself. */
browser.runtime.onMessage.addListener(function (message, sender) {
  if (message !== 'playlists' || !sender.tab) {
    return undefined;
  }
  var all = (playlists.get(sender.tab.id) || []).slice().reverse();
  var own = all.filter(function (p) { return p.page === sender.url; });
  return Promise.resolve((own.length ? own : all).map(function (p) { return p.url; }));
});
