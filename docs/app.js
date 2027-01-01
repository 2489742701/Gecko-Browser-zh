// 进场淡入：进入视口时给 .reveal 加 .in
(function () {
  var items = document.querySelectorAll('.reveal');
  if (!('IntersectionObserver' in window)) {
    items.forEach(function (el) { el.classList.add('in'); });
    return;
  }
  var io = new IntersectionObserver(function (entries) {
    entries.forEach(function (entry, i) {
      if (entry.isIntersecting) {
        // 同批出现的元素依次错开一点，形成轻微层叠感
        setTimeout(function () { entry.target.classList.add('in'); }, Math.min(i * 70, 280));
        io.unobserve(entry.target);
      }
    });
  }, { threshold: 0.12 });
  items.forEach(function (el) { io.observe(el); });
})();
