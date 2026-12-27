/*
 * For sites with "flatIcons" in the site rules. Icons made of a colour seen through a
 * mask-image are blended again for every frame below Android 5 (software rendering), and a
 * list page has hundreds of them. This shows the same picture as an ordinary background.
 *
 * Elements only get an attribute; the look comes from our own style sheet. The site can keep
 * changing its classes and styles, and the element is then looked at again.
 */
'use strict';

(function () {
  var ATTRIBUTE = 'data-gecko-icon';
  var sheet = document.createElement('style');
  var rules = new Map();   // css -> number used in the attribute
  var seen = new WeakSet();
  var queue = new Set();
  var timer = 0;

  /** The mask's picture has its own colour, normally dark grey: other colours need the mask. */
  function looksTheSame(style) {
    if (style.maskRepeat === 'repeat-x') {
      return true; // rows of rating stars, drawn in yellow
    }
    var c = (/^rgba?\(([^)]+)\)$/.exec(style.backgroundColor) || ['', ''])[1].split(',').map(Number);
    return c.length >= 3 && Math.max(c[0], c[1], c[2]) <= 110
        && Math.max(c[0], c[1], c[2]) - Math.min(c[0], c[1], c[2]) <= 12
        && (c.length === 3 || c[3] >= 0.5);
  }

  function flatCss(element) {
    var s = getComputedStyle(element);
    if (!/^url\("[^"\\]+"\)$/.test(s.maskImage) || s.backgroundImage !== 'none' || !looksTheSame(s)
        || getComputedStyle(element, '::before').content !== 'none'
        || getComputedStyle(element, '::after').content !== 'none') {
      return '';
    }
    return 'mask-image:none!important;background-color:transparent!important;background-image:'
        + s.maskImage + '!important;background-size:' + s.maskSize
        + '!important;background-repeat:' + s.maskRepeat
        + '!important;background-position:' + s.maskPosition
        + '!important;background-origin:' + s.maskOrigin + '!important';
  }

  function work() {
    timer = 0;
    var elements = Array.from(queue).filter(function (e) { return e.isConnected; });
    queue.clear();
    elements.forEach(function (e) {
      if (e.hasAttribute(ATTRIBUTE)) {
        e.removeAttribute(ATTRIBUTE);
      }
    });
    // Read everything first, then write: one style calculation instead of hundreds.
    var css = elements.map(function (e) {
      if (!seen.has(e) && getComputedStyle(e).maskImage !== 'none') {
        seen.add(e);
        observer.observe(e, {attributes: true, attributeFilter: ['class', 'style']});
      }
      return seen.has(e) ? flatCss(e) : '';
    });
    var added = '';
    var numbers = css.map(function (text) {
      if (text && !rules.has(text)) {
        rules.set(text, rules.size + 1);
        added += '[' + ATTRIBUTE + '="' + rules.size + '"]{' + text + '}\n';
      }
      return rules.get(text);
    });
    if (added) {
      sheet.append(added);
    }
    if (!sheet.isConnected) {
      (document.head || document.documentElement).append(sheet);
    }
    elements.forEach(function (e, i) {
      if (css[i]) {
        e.setAttribute(ATTRIBUTE, numbers[i]);
      }
    });
  }

  function add(root) {
    if (root.matches && root.matches('span:empty,div:empty,i:empty')) {
      queue.add(root);
    }
    root.querySelectorAll('span:empty,div:empty,i:empty').forEach(function (e) { queue.add(e); });
    if (queue.size && !timer) {
      timer = setTimeout(work, 200);
    }
  }

  var observer = new MutationObserver(function (records) {
    records.forEach(function (r) {
      if (r.type === 'attributes') {
        add(r.target);
      } else {
        r.addedNodes.forEach(function (n) {
          if (n.nodeType === 1 && n !== sheet) {
            add(n);
          }
        });
      }
    });
  });
  observer.observe(document.documentElement, {childList: true, subtree: true});
  add(document);
  window.addEventListener('load', function () { add(document); }); // late style sheets
})();
