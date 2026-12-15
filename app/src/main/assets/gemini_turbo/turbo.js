// PocketHub Gemini Turbo JS: 强制减少动态效果 + 禁止平滑滚动卡顿 + 拦截后台统计上报
(function () {
  'use strict';

  // 1. 告诉网页系统已开启「减少动态效果」，让 Gemini 主动关闭 JS 动画与流式淡入
  try {
    const origMatchMedia = window.matchMedia.bind(window);
    window.matchMedia = function (query) {
      if (typeof query === 'string' && query.indexOf('prefers-reduced-motion') !== -1) {
        return {
          matches: query.indexOf('reduce') !== -1,
          media: query,
          onchange: null,
          addListener: function () {},
          removeListener: function () {},
          addEventListener: function () {},
          removeEventListener: function () {},
          dispatchEvent: function () { return false; }
        };
      }
      return origMatchMedia(query);
    };
  } catch (_) {}

  // 2. 把所有平滑滚动强制改成瞬时滚动，流式吐字时不再掉帧
  try {
    const origScrollIntoView = Element.prototype.scrollIntoView;
    Element.prototype.scrollIntoView = function (arg) {
      if (arg && typeof arg === 'object') {
        return origScrollIntoView.call(this, Object.assign({}, arg, { behavior: 'auto' }));
      }
      return origScrollIntoView.call(this, arg);
    };

    const origScrollTo = Element.prototype.scrollTo;
    if (origScrollTo) {
      Element.prototype.scrollTo = function (a, b) {
        if (a && typeof a === 'object') {
          return origScrollTo.call(this, Object.assign({}, a, { behavior: 'auto' }));
        }
        return origScrollTo.call(this, a, b);
      };
    }
  } catch (_) {}

  // 3. 拦截后台日志/统计上报，减少低端机 CPU 与网络占用
  try {
    const origBeacon = navigator.sendBeacon ? navigator.sendBeacon.bind(navigator) : null;
    if (origBeacon) {
      navigator.sendBeacon = function (url, data) {
        const u = String(url || '');
        if (u.indexOf('play.google.com/log') !== -1 || u.indexOf('google-analytics.com') !== -1) {
          return true;
        }
        return origBeacon(url, data);
      };
    }
  } catch (_) {}
})();
