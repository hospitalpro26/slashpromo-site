(() => {
  const root = document.querySelector('.tools');
  if (!root) return;
  const search = root.querySelector('input'), city = root.querySelector('select');
  const filters = document.querySelector('.filters'), result = document.querySelector('.results');
  const index = document.getElementById('browse');
  const groups = new Map([...document.querySelectorAll('[data-guide]')].map(g=>[g.dataset.guide,g]));
  const tabs = [...filters.querySelectorAll('button')], shelves = [...document.querySelectorAll('.shelf')];
  const normalize = s => s.normalize('NFKD').toLowerCase().replace(/\p{M}/gu,'').replace(/[^\p{L}\p{N}]+/gu,' ').trim();
  const params = new URLSearchParams(location.search);
  search.value = params.get('q') || '';
  city.value = params.get('city') || '';
  if (city.selectedIndex < 0) city.selectedIndex=0;
  let category = tabs.find(t => t.dataset.tab===params.get('type'))?.dataset.tab || 'All videos';
  function apply() {
    tabs.forEach(t => t.setAttribute('aria-pressed', t.dataset.tab === category));
    let total = 0, questions = 0;
    const terms = normalize(search.value).split(' ');
    shelves.forEach(section => {
      let n = 0;
      section.querySelectorAll('.card').forEach(card => {
        const d = card.dataset;
        const match = category==='All videos' || category===d.category || (category==='Shorts' && card.classList.contains('portrait'));
        const key = normalize(d.key);
        card.hidden = !match || (city.value && d.city !== city.value) || !terms.every(term => key.includes(term));
        const group = groups.get(card.getAttribute('href'));
        if (group) {
          group.hidden = card.hidden;
          if (!group.hidden) questions += group.querySelectorAll('a').length;
        }
        if (!card.hidden) n+=Number(d.total);
      });
      total+=n;
      section.querySelector('h2 span').textContent=n;
      section.hidden = !n;
    });
    result.hidden = !search.value && !city.value && category==='All videos';
    if (index) {
      index.hidden = questions === 0;
      index.querySelector('.q-count').textContent = questions;
    }
    result.querySelector('span').textContent = total ? total+' video'+(total===1?'':'s')+' found' : 'No videos match. Try a different name or city.';
    if (/^https?:$/.test(location.protocol) && !document.body.hasAttribute('data-preview')) {
      const p = new URLSearchParams();
      if (category!=='All videos') p.set('type',category);
      if (city.value) p.set('city',city.value);
      // Keep health searches off the URL, server logs and referrer.
      history.replaceState({videoSearch:search.value},'',location.pathname+(p.size?'?'+p:''));
    }
  }
  if (history.state?.videoSearch) search.value=history.state.videoSearch;
  root.querySelector('.search').hidden=filters.hidden=false;
  tabs.forEach(t => t.addEventListener('click',()=>{category=t.dataset.tab;apply()}));
  search.addEventListener('input',apply);
  city.addEventListener('change',apply);
  result.querySelector('button').addEventListener('click',()=>{
    search.value=city.value='';category='All videos';apply();search.focus();
  });
  apply();
})();
(() => {
  const switcher = document.querySelector('button[data-alt]');
  if (!switcher) return;
  const player = document.querySelector('.player iframe');
  const title = player.title;
  const time = document.querySelector('time');
  const mainDate = time.dateTime, mainText = time.textContent;
  const link = document.querySelector('.share a');
  const primaryUrl = link.href, otherUrl = document.querySelector('.alternate a').href;
  switcher.hidden = false;
  switcher.onclick = () => {
    const earlier = player.src === switcher.dataset.main;
    player.src = earlier ? switcher.dataset.alt : switcher.dataset.main;
    player.title = title + (earlier ? ' · earlier clip' : '');
    switcher.textContent = earlier ? 'Show latest clip' : 'Show earlier clip';
    time.dateTime = earlier ? switcher.dataset.date : mainDate;
    time.textContent = earlier ? new Date(time.dateTime+'T00:00:00Z').toLocaleDateString('en-GB',{dateStyle:'medium',timeZone:'UTC'}) : mainText;
    link.href = earlier ? otherUrl : primaryUrl;
    player.focus();
    player.scrollIntoView({block:'center'});
  };
})();

(() => {
  function reveal() {
    const target = document.getElementById(location.hash.slice(1));
    if (target && target.matches('details')) {
      target.open = true;
      target.scrollIntoView({block:'start'});
    }
  }
  window.addEventListener('hashchange',reveal);
  reveal();
  if (!navigator.clipboard?.writeText) return;
  document.querySelectorAll('[data-copy]').forEach(button=>{
    const link = button.previousElementSibling;
    link.hidden = true;
    button.hidden = false;
    button.setAttribute('aria-live','polite');
    button.onclick = async () => {
      try {
        await navigator.clipboard.writeText(location.origin + location.pathname + '#' + button.dataset.copy);
        button.textContent = 'Link copied';
        setTimeout(()=>{button.textContent='Copy link';},2300);
      } catch {
        button.hidden = true;
        link.hidden = false;
        link.focus();
      }
    };
  });
})();
