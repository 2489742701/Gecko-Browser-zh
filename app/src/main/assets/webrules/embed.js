'use strict';
var params = new URLSearchParams(location.search);
var url = params.get('u') || '';
var link = document.getElementById('load');
link.textContent = '\u25b6  ' + (params.get('n') || 'Embedded content') + ' \u2013 tap to load';
link.addEventListener('click', function (e) {
  e.preventDefault();
  if (/^https?:\/\//.test(url)) {
    browser.runtime.sendMessage({load: url, page: params.get('p')}).then(function () { location.replace(url); });
  }
});
