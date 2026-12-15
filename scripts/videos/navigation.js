(function () {
  'use strict';
  const nav = document.querySelector('header nav[data-nav],header nav[aria-label="Health news navigation"]');
  if (!nav || nav.querySelector('a[href="/videos/"]') || /^\/(?:api|admin|analytics|qa-admin|control-center|review|automation)(\/|$)/.test(location.pathname)) return;
  const a = document.createElement('a');
  a.href = '/videos/';
  a.textContent = 'Videos';
  const ref = nav.querySelector('a[href="/health-news/"]') || nav.querySelector('a[href="/doctors/"]');
  if (ref) ref.after(a);
  else nav.append(a);
  if (nav.classList.contains('navlinks')) nav.style.flexWrap = 'wrap';
  const profiles = /*PROFILE_MAP*/{};
  const target = profiles[location.pathname];
  const title = document.querySelector('main h1');
  if (target && title && !document.querySelector('a[href="'+target+'"]')) {
    const link = document.createElement('a');
    link.href = target;
    link.textContent = '▶ Watch introduction';
    link.style.cssText = 'display:inline-flex;align-items:center;min-height:44px;padding:9px 16px;margin-block:10px;background:#fff;color:#075e62;border:1px solid #87bfbd;border-radius:12px;font-size:15px;font-weight:700';
    title.after(link);
  }
})();
