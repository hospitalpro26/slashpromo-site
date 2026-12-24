/* Reusable Shikarpur-only advertiser: one city-scoped loader for all published and future Shikarpur routes. */
(function(){
  "use strict";
  if(!/^\/(?:shikarpur|doctors\/shikarpur|hospitals\/shikarpur)(?:\/|$)/i.test(window.location.pathname))return;
  if(document.querySelector('script[data-shikarpur-babu-ad]'))return;
  var script=document.createElement("script");
  script.src="/assets/shikarpur-babu-ad.js?v=20261111-babu-wa1";
  script.setAttribute("data-shikarpur-babu-ad","");
  document.head.appendChild(script);
})();
/* SlashPromo lightweight interactions, with anonymous aggregate analytics. */
(function(){
  "use strict";

/* A small, text-only city navigation row and GEO-specific search copy. */
  if(!document.getElementById("sp-city-nav-contrast-v3"))document.head.insertAdjacentHTML("beforeend","<style id=\"sp-city-nav-contrast-v3\">/* Always-visible high contrast city navigation — small text, spaced links. */\nnav.sp-quicknav[data-sp-city-nav]{background:#111a32!important;color:#eaf3ff!important;border-top:1px solid #263e63!important;border-bottom:1px solid #365075!important;box-shadow:inset 0 1px 0 #ffffff0c!important}\nnav.sp-quicknav[data-sp-city-nav]>.wrap{padding-top:10px!important;padding-bottom:11px!important}\nnav.sp-quicknav[data-sp-city-nav] .sp-quicknav-inner{display:flex!important;flex-direction:row!important;align-items:center!important;flex-wrap:nowrap!important;justify-content:flex-start!important;gap:0 8px!important;white-space:nowrap!important;overflow-x:auto!important;overscroll-behavior-x:contain;scrollbar-width:none;min-height:0!important;padding:0 0 1px!important}\nnav.sp-quicknav[data-sp-city-nav] .sp-quicknav-inner::-webkit-scrollbar{display:none}\nnav.sp-quicknav[data-sp-city-nav] a{display:inline-block!important;flex:0 0 auto!important;color:#edf6ff!important;font-size:13px!important;line-height:1.55!important;font-weight:700!important;letter-spacing:0!important;text-decoration:none!important;white-space:nowrap!important}\nnav.sp-quicknav[data-sp-city-nav] a:hover,nav.sp-quicknav[data-sp-city-nav] a[aria-current=\"page\"]{color:#80ead8!important;text-decoration:underline!important;text-decoration-color:#80ead8!important;text-underline-offset:4px!important}\nnav.sp-quicknav[data-sp-city-nav] .sp-quicknav-sep{flex:0 0 auto!important;color:#8da4c9!important;font-size:12px!important;line-height:1!important;padding:0!important}\nnav.sp-quicknav[data-sp-city-nav] p.sp-quicknav-message{display:block!important;margin:7px 0 0!important;padding:8px 0 0!important;border-top:1px solid #ffffff27!important;background:transparent!important;color:#cad9ef!important;font-size:12px!important;font-weight:450!important;line-height:1.65!important;letter-spacing:0!important;max-width:100%!important}\nnav.sp-quicknav[data-sp-city-nav] a:focus-visible{outline:2px solid #80ead8!important;outline-offset:3px!important;border-radius:2px!important}\n@media(max-width:560px){nav.sp-quicknav[data-sp-city-nav]>.wrap{padding-top:9px!important;padding-bottom:11px!important}nav.sp-quicknav[data-sp-city-nav] .sp-quicknav-inner{gap:0 7px!important}nav.sp-quicknav[data-sp-city-nav] a{font-size:12px!important}nav.sp-quicknav[data-sp-city-nav] .sp-quicknav-sep{font-size:11px!important}nav.sp-quicknav[data-sp-city-nav] p.sp-quicknav-message{font-size:11.5px!important;line-height:1.55!important}}\n</style>");
  const header=document.querySelector(".site-header, .sitehead");
  if(header&&!document.querySelector("[data-sp-city-nav]"))header.insertAdjacentHTML("afterend","<nav class=\"sp-quicknav\" aria-label=\"Quick city links\" data-sp-city-nav><div class=\"wrap\"><div class=\"sp-quicknav-inner\"><a href=\"/\" data-city-shortcut=\"home\">Home</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/sukkur/\" data-city-shortcut=\"sukkur\">Sukkur</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/khairpur/\" data-city-shortcut=\"khairpur\">Khairpur</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/karachi/\" data-city-shortcut=\"karachi\">Karachi</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/hyderabad/\" data-city-shortcut=\"hyderabad\">Hyderabad</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/shikarpur/\" data-city-shortcut=\"shikarpur\">Shikarpur</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/pano-aqil/\" data-city-shortcut=\"pano-aqil\">Pano Aqil</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/ghotki/\" data-city-shortcut=\"ghotki\">Ghotki</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/ratodero/\" data-city-shortcut=\"ratodero\">Ratodero</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/larkana/\" data-city-shortcut=\"larkana\">Larkana</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/lahore/\" data-city-shortcut=\"lahore\">Lahore</a><span class=\"sp-quicknav-sep\" aria-hidden=\"true\">/</span><a href=\"/sheikhupura/\" data-city-shortcut=\"sheikhupura\">Sheikhupura</a></div><p class=\"sp-quicknav-message\">Explore doctors, hospitals and healthcare information across Pakistan. Open published profiles and verify current OPD timings directly before visiting.</p></div></nav>");
  // Existing city landing pages embed an older copy of this navigation.
  // Add the new city without replacing their original links or duplicating the row.
  const quickLinks=document.querySelector('[data-sp-city-nav] .sp-quicknav-inner');
  if(quickLinks && !quickLinks.querySelector('[data-city-shortcut="sheikhupura"]')){
    const sep=document.createElement("span");
    sep.className="sp-quicknav-sep";
    sep.setAttribute("aria-hidden","true");
    sep.textContent="/";
    const link=document.createElement("a");
    link.href="/sheikhupura/";
    link.dataset.cityShortcut="sheikhupura";
    link.textContent="Sheikhupura";
    quickLinks.append(sep,link);
  }
  if(quickLinks && !quickLinks.querySelector('[data-city-shortcut="all"]')){
    const allCities=document.createElement("a");
    allCities.href="/cities/";allCities.dataset.cityShortcut="all";allCities.textContent="All cities";
    quickLinks.prepend(allCities);
  }
  const activeShortcut=location.pathname==="/"
    ? "home"
    : location.pathname.match(/^\/(?:doctors\/|hospitals\/)?(sukkur|khairpur|karachi|hyderabad|shikarpur|pano-aqil|ghotki|ratodero|larkana|lahore|sheikhupura)(?:\/|$)/i)?.[1]?.toLowerCase();
  if(activeShortcut){
    const activeLink=document.querySelector('[data-sp-city-nav] [data-city-shortcut="'+activeShortcut+'"]');
    if(activeLink)activeLink.setAttribute("aria-current","page");
  }
  const cityCopy=document.querySelector(".sp-quicknav-message");
  const cityLabel={sukkur:"Sukkur",khairpur:"Khairpur",karachi:"Karachi",hyderabad:"Hyderabad",shikarpur:"Shikarpur","pano-aqil":"Pano Aqil",ghotki:"Ghotki",ratodero:"Ratodero",larkana:"Larkana",lahore:"Lahore",sheikhupura:"Sheikhupura"}[activeShortcut];
  if(cityCopy&&cityLabel)cityCopy.textContent="Explore published doctor profiles and healthcare information in "+cityLabel+", Pakistan. Confirm OPD timings and appointment arrangements with the provider.";

  const navButton=document.querySelector("[data-menu-toggle]");
  const nav=document.querySelector("[data-nav]");
  if(navButton&&nav){
    const close=()=>{nav.classList.remove("open");navButton.setAttribute("aria-expanded","false");document.body.classList.remove("menu-open");};
    navButton.addEventListener("click",()=>{const open=nav.classList.toggle("open");navButton.setAttribute("aria-expanded",String(open));document.body.classList.toggle("menu-open",open);});
    document.addEventListener("pointerdown",event=>{if(!nav.contains(event.target)&&!navButton.contains(event.target))close();});
    nav.addEventListener("focusout",event=>{if(event.relatedTarget&&!nav.contains(event.relatedTarget)&&event.relatedTarget!==navButton)close();});
    nav.querySelectorAll("a").forEach(a=>a.addEventListener("click",close));
    document.addEventListener("keydown",e=>{if(e.key==="Escape"&&nav.classList.contains("open")){close();navButton.focus();}});
  }
  document.querySelectorAll("[data-year]").forEach(el=>el.textContent=String(new Date().getFullYear()));
  const search=document.querySelector("[data-spot-search]");
  const cards=[...document.querySelectorAll("[data-spot-card]")];
  const filters=[...document.querySelectorAll("[data-spot-filter]")];
  const empty=document.querySelector("[data-spot-empty]");
  let current="all";
  const refresh=()=>{const q=(search?.value||"").trim().toLocaleLowerCase(),visible=cards.reduce((count,card)=>{
    const cat=card.dataset.category||"";
    const matchCat=current==="all"||cat===current;
    const matchText=!q||(card.dataset.keywords||card.textContent||"").toLocaleLowerCase().includes(q);
    card.hidden=!(matchCat&&matchText);return count+(matchCat&&matchText?1:0);
  },0);if(empty)empty.hidden=visible!==0;};
  if(cards.length){search?.addEventListener("input",refresh);filters.forEach(btn=>btn.addEventListener("click",()=>{
    current=btn.dataset.spotFilter||"all";filters.forEach(x=>x.setAttribute("aria-pressed",String(x===btn)));refresh();
  }));refresh();}
  document.querySelectorAll("[data-copy-email]").forEach(btn=>btn.addEventListener("click",async()=>{
    const email=btn.dataset.copyEmail;
    if(!email)return;
    try{await navigator.clipboard.writeText(email);btn.textContent="Copied ✓";setTimeout(()=>btn.textContent="Copy email",1800);}
    catch(_){window.location.href="mailto:"+email;}
  }));
})();
/* Activate live sponsored placements without changing existing site routes. */
import("/assets/sponsored.js").catch(()=>{});

/* Show the approved contextual Slashcure strip on suitable public pages. */
import("/assets/slashcure-strip.js?v=20261106-darkbrand3").catch(()=>{});

/* Present verified SlashPromo and Slashcure profile destinations together. */
import("/assets/cross-profile-links.js?v=20261109-patient3").catch(()=>{});


/* Enhance the text "Slashcure" everywhere, including dynamically generated
   directory cards. Link destinations, accessible link text and indexing stay intact. */
(function () {
  "use strict";
  const BRAND = /slashcure/i;
  const PARTS = /(slashcure)/gi;
  const EXCLUDE = "script,style,noscript,textarea,option,select,svg,math,code,pre,[contenteditable],[data-sp-slashcure-wordmark]";
  const styleId = "sp-slashcure-colorwordmark-v3";

  if (!document.getElementById(styleId)) {
    const style = document.createElement("style");
    style.id = styleId;
    style.textContent = "\n/* Site-wide Slashcure typography: dark Slash blue + red on white profile buttons; text only, no icon. */\n.sp-slashcure-wordmark{\n  display:inline;\n  white-space:nowrap;\n  font-weight:850;\n  letter-spacing:-.015em;\n}\n.sp-slashcure-wordmark .sp-slashcure-blue{color:#195eb4!important}\n.sp-slashcure-wordmark .sp-slashcure-red{color:#c62d43!important}\n:is(.page-hero,.site-footer,.sp-slashcure-frame,.sc-promo-strip,\n.sp-shk-action-partner,.sp-shk-slashcure,\n.sp-shk-aside-link,.sp-shk-action-partner,.sp-gastro-hero,\n.sp-profile-hero,.sp-shk-hospital-hero,.btn.dark) .sp-slashcure-wordmark .sp-slashcure-blue{color:#195eb4!important}\n:is(.page-hero,.site-footer,.sp-slashcure-frame,.sc-promo-strip,\n.sp-shk-action-partner,.sp-shk-slashcure,\n.sp-shk-aside-link,.sp-gastro-hero,.sp-profile-hero,\n.sp-shk-hospital-hero,.btn.dark) .sp-slashcure-wordmark .sp-slashcure-red{color:#c62d43!important}\n/* Ensure dark-blue/red lettering remains legible over dark hero, navigation and footer surfaces. */\n:is(.page-hero,.site-footer,.sp-slashcure-frame,.sp-gastro-hero,.sp-profile-hero,.sp-shk-hospital-hero,.btn.dark,.kh-hero) .sp-slashcure-wordmark{display:inline-block;background:#fff!important;padding:1px 4px;border-radius:5px;white-space:nowrap}\n\n/* Doctor and hospital cross-profile actions always show the dark brand colors on white buttons. */\n.sp-cross-link:is(.sp-cross-link-external,.sp-cross-link-fallback){background:#fff!important;border-color:#b5d4eb!important}\n.sp-cross-link:is(.sp-cross-link-external,.sp-cross-link-fallback) .sp-slashcure-wordmark .sp-slashcure-blue{color:#195eb4!important}\n.sp-cross-link:is(.sp-cross-link-external,.sp-cross-link-fallback) .sp-slashcure-wordmark .sp-slashcure-red{color:#c62d43!important}\n";
    document.head.appendChild(style);
  }

  const upgrade = (node) => {
    if (!node || node.nodeType !== 3 || !BRAND.test(node.nodeValue || "")) return;
    const parent = node.parentElement;
    if (!parent || parent.closest(EXCLUDE)) return;
    const pieces = node.nodeValue.split(PARTS);
    if (pieces.length === 1) return;
    const frag = document.createDocumentFragment();
    for (const part of pieces) {
      if (!part) continue;
      if (!/^slashcure$/i.test(part)) {
        frag.appendChild(document.createTextNode(part));
        continue;
      }
      const mark = document.createElement("span");
      mark.className = "sp-slashcure-wordmark";
      mark.dataset.spSlashcureWordmark = "";
      const blue = document.createElement("span");
      blue.className = "sp-slashcure-blue";
      blue.textContent = "Slash";
      const red = document.createElement("span");
      red.className = "sp-slashcure-red";
      red.textContent = "cure";
      mark.append(blue, red);
      frag.appendChild(mark);
    }
    parent.replaceChild(frag, node);
  };

  const scan = (root) => {
    if (!root) return;
    if (root.nodeType === 3) return upgrade(root);
    if (root.nodeType !== 1 && root.nodeType !== 11) return;
    if (root.nodeType === 1 && (root.matches(EXCLUDE) || root.closest("[data-sp-slashcure-wordmark]"))) return;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    const targets = [];
    let current;
    while ((current = walker.nextNode())) if (BRAND.test(current.nodeValue || "")) targets.push(current);
    for (const target of targets) upgrade(target);
  };

  const init = () => {
    scan(document.body);
    if (!window.MutationObserver || !document.body) return;
    new MutationObserver((changes) => {
      for (const change of changes) {
        if (change.type === "characterData") scan(change.target);
        else for (const added of change.addedNodes) scan(added);
      }
    }).observe(document.body, {subtree:true,childList:true,characterData:true});
  };
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init, {once:true});
  else init();
})();

/* One moderated, page-specific Q&A for every published city doctor, hospital,
   clinic, laboratory, local specialty and health-topic page. City roots load
   the module directly. No duplicate forms or cross-city question threads. */
(function(){
  "use strict";
  const supported=new Set(["sukkur","khairpur","shikarpur","ghotki","karachi","hyderabad","pano-aqil"]);
  const parts=location.pathname.toLowerCase().split("/").filter(Boolean);
  const isCitySubpage=supported.has(parts[0])&&parts.length>1;
  const isProviderSubpage=["doctors","hospitals","clinics","laboratories"].includes(parts[0])
    &&supported.has(parts[1])&&parts.length>2;
  if(!(isCitySubpage||isProviderSubpage)||document.querySelector('script[src*="/assets/city-questions.js"]'))return;
  const script=document.createElement("script");
  script.src="/assets/city-questions.js?v=20261108-qahistory5";
  script.async=true;
  document.head.appendChild(script);
})();


/* WhatsApp-first contact on every public page.
   No private inbox save, CAPTCHA, API, or message data stored before handoff. */
(function(){
  "use strict";
  if(/^\/(?:qa-admin|admin|analytics|enquiries|api|control-center|secure-backups)(?:\/|$)/i.test(location.pathname))return;
  const init=()=>{
    if(!document.body||document.getElementById("sp-wa-query-panel"))return;
    const contact="923352648572";
    const toggle=document.createElement("button");
    toggle.type="button";toggle.id="sp-team-whatsapp-float";toggle.className="sp-team-whatsapp-float";
    toggle.title="Write a WhatsApp message to the SlashPromo team";
    toggle.setAttribute("aria-label","Write a message to the SlashPromo team on WhatsApp");
    toggle.setAttribute("aria-controls","sp-wa-query-panel");
    toggle.setAttribute("aria-expanded","false");
    toggle.innerHTML='<svg class="sp-team-whatsapp-mark" viewBox="0 0 24 24" aria-hidden="true" focusable="false" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M20.2 11.6a8.4 8.4 0 0 1-12.6 7.2L3 20.1l1.2-4.4a8.4 8.4 0 1 1 16-4.1Z"/><path d="M8.7 8.3c.4 3.2 2.4 5.3 5.5 6.1l1.4-1.6"/></svg><span class="sp-team-whatsapp-copy"><strong>Message on WhatsApp</strong><small>Ask us a question</small></span>';
    const panel=document.createElement("section");
    panel.id="sp-wa-query-panel";panel.className="sp-wa-query-panel";
    panel.setAttribute("role","region");panel.setAttribute("aria-labelledby","sp-wa-query-title");panel.hidden=true;
    panel.innerHTML=[
      '<div class="sp-wa-query-head"><div><h2 id="sp-wa-query-title">Message us on WhatsApp</h2><p>Your message will appear in WhatsApp.</p></div><button type="button" class="sp-wa-query-close" aria-label="Close WhatsApp form">×</button></div>',
      '<form id="sp-wa-query-form" class="sp-wa-query-form" action="https://wa.me/'+contact+'" method="get" target="_blank" rel="noopener noreferrer">',
      '<label for="sp-wa-name">Your name *</label><input id="sp-wa-name" type="text" maxlength="100" autocomplete="name" placeholder="Enter your name" required>',
      '<label for="sp-wa-address">City / Area *</label><input id="sp-wa-address" type="text" maxlength="120" autocomplete="address-level2" placeholder="Your city or area, not a home address" required>',
      '<label for="sp-wa-question">Your message *</label><textarea id="sp-wa-question" rows="4" minlength="5" maxlength="1200" placeholder="Ask about a doctor, OPD, hospital or SlashPromo. Please do not share patient records." required></textarea>',
      '<div class="sp-wa-source"><strong>Related page</strong><span id="sp-wa-source-label"></span></div>',
      '<input id="sp-wa-prefilled" type="hidden" name="text" value="">',
      '<p class="sp-wa-privacy">No extra contact details needed. Your message will be prepared in WhatsApp, not saved on SlashPromo. Please avoid patient records or other sensitive information. Not for emergencies.</p>',
      '<button id="sp-wa-send" type="submit" class="sp-wa-submit">Continue to WhatsApp ↗</button>',
      '<p class="sp-wa-privacy">WhatsApp opens with the message prepared. <strong>Press Send in WhatsApp</strong> to deliver it. <a href="/contact/">Other contact options</a>.</p>',
      '</form>'
    ].join("");
    document.body.append(toggle,panel);
    const form=panel.querySelector("#sp-wa-query-form");
    const parts=location.pathname.toLowerCase().split("/").filter(Boolean);
    const cities=new Set(["sukkur","khairpur","shikarpur","ghotki","karachi","hyderabad","lahore","pano-aqil"]);
    let category="SlashPromo page";
    if(!parts.length)category="Homepage";
    else if(parts.length===1&&cities.has(parts[0]))category="City directory";
    else if(parts[0]==="doctors"&&parts.length===3)category="Doctor profile";
    else if(parts[0]==="hospitals"&&parts.length===3)category="Hospital profile";
    else if(parts[0]==="doctors")category="Doctors directory";
    else if(parts[0]==="hospitals")category="Hospital directory";
    else if(cities.has(parts[0]))category="City information";
    const title=(document.querySelector("main h1")?.textContent||document.title||"SlashPromo").replace(/\s+/g," ").trim().slice(0,130);
    let pageUrl="https://slashpromo.com"+location.pathname;
    try{
      const canonical=document.querySelector('link[rel="canonical"]');
      const resolved=new URL(canonical?.href||location.href,location.origin);
      if(["slashpromo.com","www.slashpromo.com"].includes(resolved.hostname)){
        resolved.search="";resolved.hash="";pageUrl=resolved.href;
      }
    }catch{}
    panel.querySelector("#sp-wa-source-label").textContent=category+" — "+title;
    function open(value){
      panel.hidden=!value;toggle.setAttribute("aria-expanded",String(value));
      if(value)panel.querySelector("#sp-wa-name").focus();
      else toggle.focus();
    }
    toggle.addEventListener("click",()=>{
      const next=panel.hidden;open(next);
      if(next)window.slashpromoTrack?.("whatsapp_open");
    });
    panel.querySelector(".sp-wa-query-close").addEventListener("click",()=>open(false));
    document.addEventListener("keydown",event=>{if(event.key==="Escape"&&!panel.hidden)open(false)});
    document.addEventListener("pointerdown",event=>{
      if(!panel.hidden&&!panel.contains(event.target)&&!toggle.contains(event.target)){
        panel.hidden=true;toggle.setAttribute("aria-expanded","false");
      }
    });
    form.addEventListener("submit",event=>{
      if(!form.reportValidity()){event.preventDefault();return}
      const name=form.querySelector("#sp-wa-name").value.trim();
      const area=form.querySelector("#sp-wa-address").value.trim();
      const question=form.querySelector("#sp-wa-question").value.trim();
      if(!name||!area||question.length<5){event.preventDefault();return}
      // Only the hidden text field is submitted to the WhatsApp URL, directly
      // by the browser after the visitor clicks the form's submit button.
      const message=[
        "Hello SlashPromo Team,",
        "Name: "+name,
        "City / Area: "+area,
        "",
        "My message:",
        question,
        "",
        "From: "+category,
        "Page: "+title,
        "Link: "+pageUrl
      ].join("\n");
      form.querySelector("#sp-wa-prefilled").value=message;
      window.slashpromoTrack?.("whatsapp_continue");
    });
  };
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",init,{once:true});
  else init();
})();


/* SlashPromo privacy-conscious site analytics: aggregate event counters only.
   No cookies, visitor IDs, IPs, search terms, form names or medical details. */
(function(){
  "use strict";
  if(/^\/(?:admin|qa-admin|analytics|api)(?:\/|$)/i.test(location.pathname))return;
  const canonical=document.querySelector('link[rel="canonical"]');
  let path=location.pathname;
  try{
    if(canonical){
      const url=new URL(canonical.href,location.origin);
      if(["slashpromo.com","www.slashpromo.com"].includes(url.hostname))path=url.pathname;
    }
  }catch{}
  if(!/^\/(?:[a-z0-9-]+\/){0,5}$/.test(path))return;
  const events=new Set(["page_view","slashcure_click","whatsapp_open","whatsapp_continue","qa_submitted"]);
  window.slashpromoTrack=function(event){
    if(!events.has(event))return;
    const body=JSON.stringify({event,path});
    try{
      if(navigator.sendBeacon&&navigator.sendBeacon("/api/analytics",new Blob([body],{type:"text/plain;charset=UTF-8"})))return;
      fetch("/api/analytics",{method:"POST",headers:{"Content-Type":"text/plain;charset=UTF-8"},body,keepalive:true,credentials:"omit"}).catch(()=>{});
    }catch{}
  };
  const view=()=>window.slashpromoTrack("page_view");
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",view,{once:true});
  else view();
  /* The same delegated listener covers static links and dynamically added
     doctor/hospital buttons. Middle-click navigation is also counted once. */
  const recordSlashcureClick=event=>{
    if(event.defaultPrevented || (event.type==="auxclick" && event.button!==1))return;
    const anchor=event.target.closest?.("a[href]");
    if(!anchor)return;
    try{
      const dest=new URL(anchor.href,location.href);
      if(dest.protocol==="https:" &&
         (dest.hostname==="slashcure.com"||dest.hostname==="www.slashcure.com"))
        window.slashpromoTrack("slashcure_click");
    }catch{}
  };
  document.addEventListener("click",recordSlashcureClick);
  document.addEventListener("auxclick",recordSlashcureClick);
})();

/* Visitors browsing three public pages may optionally share browser location
   to prioritize the nearest listed city. Permission is never requested automatically. */
(function(){
  "use strict";
  if(/^\/(?:admin|qa-admin|control-center|analytics|enquiries|secure-backups|api)(?:\/|$)/i.test(location.pathname))return;
  const link=document.createElement("link");
  link.rel="stylesheet";
  link.href="/assets/location-personalization.css?v=20261109-consent4";
  document.head.appendChild(link);
  import("/assets/location-personalization.js?v=20261109-consent4").catch(()=>{});
})();


/* Slashcure discovery: contextual, accessible and non-intrusive.
   Uses only links already published in the page; never fabricates profiles. */
(function(){
  "use strict";
  function render(){
    if(document.getElementById("sp-slashcure-discovery-v1"))return;
    if(/^\/(?:admin|qa-admin|control-center|analytics|enquiries|secure-backups|api|review|automation)(?:\/|$)/i.test(location.pathname))return;
    const main=document.querySelector("main");
    if(!main)return;
    const pagePath=location.pathname;
    const doctorPage=/^\/doctors\/[^/]+\/[^/]+\/?$/.test(pagePath);
    const hospitalPage=/^\/hospitals\/[^/]+\/[^/]+\/?$/.test(pagePath);
    const relevant=[...main.querySelectorAll("a[href]")].filter(a=>{
      try{const url=new URL(a.href,location.href);return url.protocol==="https:" && url.hostname==="slashcure.com" && url.pathname!=="/" && !url.search;}catch{return false;}
    });
    const pageSlug=pagePath.split("/").filter(Boolean).slice(-1)[0]||"";
    let exact=null;
    if(doctorPage || hospitalPage){
      exact=relevant.find(a=>{
        const slug=new URL(a.href).pathname.split("/").filter(Boolean).slice(-1)[0];
        return slug===pageSlug;
      })||null;
    }
    const section=document.createElement("section");
    section.id="sp-slashcure-discovery-v1";
    section.setAttribute("aria-label","Explore healthcare on Slashcure");
    section.className="sp-slashcure-discovery";
    const wrap=document.createElement("div");wrap.className="sp-slashcure-discovery-inner";
    const text=document.createElement("div");
    const eyebrow=document.createElement("span");eyebrow.className="sp-slashcure-discovery-eyebrow";eyebrow.textContent="HEALTHCARE, CONNECTED";
    const h=document.createElement("h2");h.textContent="Explore on Slashcure.com";
    const p=document.createElement("p");
    p.textContent=doctorPage?"Find public doctor profiles and available contact or appointment options. Confirm the latest details on Slashcure.":hospitalPage?"Browse hospital and doctor profiles, and check the latest published information on Slashcure.":"Discover doctors, hospitals and healthcare services across Pakistan. Check provider details and available contact options on Slashcure.";
    text.append(eyebrow,h,p);
    const actions=document.createElement("div");actions.className="sp-slashcure-discovery-actions";
    function action(href,label,isPrimary){
      const a=document.createElement("a");
      a.href=href;a.textContent=label;a.target="_blank";a.rel="noopener noreferrer";
      a.className="sp-slashcure-discovery-link"+(isPrimary?" sp-primary":"");
      actions.appendChild(a);
    }
    if(exact)action(exact.href,doctorPage?"View this doctor's Slashcure profile":"View this hospital on Slashcure",true);
    action("https://slashcure.com/","Explore Slashcure.com",!exact);
    wrap.append(text,actions);section.appendChild(wrap);
    const footer=document.querySelector("footer");
    if(footer&&footer.parentNode)footer.parentNode.insertBefore(section,footer);
    else main.appendChild(section);
    if(!document.getElementById("sp-slashcure-discovery-style-v1")){
      const style=document.createElement("style");
      style.id="sp-slashcure-discovery-style-v1";
      style.textContent=".sp-slashcure-discovery{background:#f0f6ff;color:#102b53;border-top:1px solid #cbdcf3;border-bottom:1px solid #cbdcf3;padding:24px 16px}.sp-slashcure-discovery-inner{max-width:1120px;margin:auto;display:flex;align-items:center;justify-content:space-between;gap:24px;flex-wrap:wrap}.sp-slashcure-discovery-eyebrow{font-size:11px;font-weight:800;letter-spacing:.09em;color:#ad1e3a}.sp-slashcure-discovery h2{font-size:clamp(20px,2.4vw,28px);color:#123d7a;margin:5px 0 7px;line-height:1.2}.sp-slashcure-discovery p{font-size:14px;line-height:1.6;margin:0;max-width:620px;color:#344a68}.sp-slashcure-discovery-actions{display:flex;gap:10px;flex-wrap:wrap}.sp-slashcure-discovery-link{border:1px solid #145db0;color:#145db0;background:white;text-decoration:none;font-size:13px;font-weight:750;border-radius:9px;padding:12px 16px;display:inline-block}.sp-slashcure-discovery-link.sp-primary{background:#165cae;color:white}.sp-slashcure-discovery-link:hover{text-decoration:underline}.sp-slashcure-discovery-link:focus-visible{outline:3px solid #f0a23c;outline-offset:3px}@media(max-width:560px){.sp-slashcure-discovery-actions{width:100%}.sp-slashcure-discovery-link{flex:1;text-align:center}}";
      document.head.appendChild(style);
    }
  }
  if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",render,{once:true});
  else render();
})();

/* Android Phase A preview: load app enhancements only on public routes.
   The existing navigation, analytics and directory behavior are unchanged. */
(function(){
  "use strict";
  if(/^\/(?:api|admin|qa-admin|control-center|analytics|enquiries|secure-backups|review|automation)(?:\/|$)/i.test(location.pathname))return;
  if(!document.querySelector('link[data-pwa-mobile]')){
    var css=document.createElement("link");css.rel="stylesheet";css.href="/assets/pwa-mobile.css?v=1";css.dataset.pwaMobile="";
    document.head.appendChild(css);
  }
  if(!document.querySelector('script[data-pwa-mobile]')){
    var script=document.createElement("script");script.src="/assets/pwa-mobile.js?v=1";script.defer=true;script.dataset.pwaMobile="";
    document.head.appendChild(script);
  }
})();

/* SlashPromo video navigation */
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
  const profiles = {
  "/doctors/sukkur/dr-murk-channa/": "/videos/dr-murk-channa/",
  "/hospitals/hyderabad/tabba-heart-institute/": "/videos/tabba-heart-institute-hyderabad/",
  "/doctors/sukkur/dr-dost-muhammad/": "/videos/dr-dost-muhammad/",
  "/doctors/pano-aqil/dr-hina-soomro/": "/videos/dr-hina-soomro/",
  "/doctors/hyderabad/dr-ali-haseeb-qazi/": "/videos/dr-ali-haseeb-qazi/",
  "/doctors/sukkur/dr-aftab-ahmed-mughal/": "/videos/dr-aftab-ahmed-mughal/",
  "/doctors/sukkur/dr-naveed-ahmed-mahar/": "/videos/dr-naveed-ahmed-mahar/",
  "/hospitals/khairpur/ali-medical-center-khairpur/": "/videos/ali-medical-center-khairpur/",
  "/doctors/sukkur/dr-aisha-aman/": "/videos/dr-aisha-aman/",
  "/doctors/sukkur/dr-bashir-ahmed-khoso/": "/videos/dr-bashir-ahmed-khoso/",
  "/doctors/sukkur/dr-aneel-ahmed-ghanghro/": "/videos/dr-aneel-ahmed-ghanghro/",
  "/doctors/sukkur/dr-sajjad-sarwar/": "/videos/dr-sajjad-sarwar-mahar/",
  "/doctors/khairpur/dr-bakhtawar-bilal-soomro/": "/videos/dr-bakhtawar-bilal-soomro/",
  "/doctors/ghotki/dr-imran-ali-kalwar/": "/videos/dr-imran-ali-kalwar-418e1a81/"
};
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

/* End video navigation */

/* Sindh Rescue 1122 */
;(() => {
  const city = /(?:^|\/)(?:sukkur|karachi|hyderabad|khairpur|shikarpur|ghotki|pano-aqil|ratodero|larkana|badin|thatta|nawabshah|mirpur-khas|mirpurkhas|jacobabad|dadu|sindh)(?:\/|-|$)/i;
  const emergency = /\bemergenc(?:y|ies)\b|\bambulance\b|\burgent medical (?:help|attention|care)\b|ایمرجنسی|ہنگامی|ایمبولینس/i;
  const main = document.querySelector('main, article, #main');
  if (!main || !city.test(location.pathname) || main.querySelector('a[href="tel:1122"]')) return;
  const trigger = [...main.querySelectorAll('h1,h2,h3,h4,p,li,summary,td,dd,blockquote,strong,span')]
    .find(el => !el.closest('footer,nav,template,script,style,[hidden]') && emergency.test(el.textContent));
  if (!trigger) return;
  const notice = document.createElement('aside');
  notice.setAttribute('aria-label','Sindh Emergency Rescue Service');
  notice.style.cssText='margin:16px auto;padding:14px;max-width:760px;background:#fff4f3;border:1px solid #eeaaa6;border-radius:14px;text-align:center;color:#721812;grid-column:1/-1';
  notice.innerHTML = '<a href="tel:1122" style="display:inline-block;background:#a51520;color:white;padding:12px 18px;border-radius:9px;font:bold 17px/1.45 system-ui;text-decoration:underline">Call 1122 in case of emergency</a><div lang="ur" dir="rtl" style="font-size:18px;line-height:2;color:#721812">سندھ میں ہنگامی صورتِ حال میں 1122 پر کال کریں۔</div>';
  const title = main.querySelector('h1');
  if (title && !title.closest('a,button,details,[hidden]')) title.after(notice);
  else main.prepend(notice);
})();
