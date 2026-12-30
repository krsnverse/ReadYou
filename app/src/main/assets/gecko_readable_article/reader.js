(() => {
  // No network requests, cookies, hidden content, or page scripts are accessed.
  
  const limit = 150000;
  function visible(element) {
    if (!element.getClientRects().length) return false;
    for (let e = element; e && e.nodeType === 1; e = e.parentElement) {
      const style = getComputedStyle(e);
      if (e.hidden || e.getAttribute("aria-hidden") === "true" ||
          style.display === "none" || style.visibility !== "visible" ||
          Number(style.opacity) === 0 || style.contentVisibility === "hidden") return false;
      if (e.matches("nav, footer, aside, form, dialog, [role=dialog], [role=navigation]")) return false;
      if ((style.overflowY === "hidden" || style.overflowY === "clip") &&
          e.scrollHeight > e.clientHeight + 10) return false;
    }
    return true;
  }
  function capture() {
    // Only material that the current publisher page displays as an article.
    function imageURL(img) {
      const set = img.dataset?.srcset || img.srcset || img.closest?.('picture')?.querySelector('source[srcset]')?.srcset || '';
      const choices = set.split(',').map(x=>x.trim().split(/\s+/)).sort((a,b)=>parseFloat(b[1])-parseFloat(a[1])).map(x=>x[0]);
      for(const value of [img.dataset?.original,img.dataset?.lazySrc,img.dataset?.src,img.getAttribute('data-lazy'),img.getAttribute('data-original-src'),...choices,img.currentSrc,img.getAttribute('src')]){
        if(!value || /placeholder|blank\.gif|spacer\.|default[-_]image|transparent\.|\/logo[.-]|loading\.gif|advertisement/i.test(value))continue;
        try {const u=new URL(value,document.baseURI); if(u.protocol==='https:'&&!u.username&&!u.password)return u.href;}catch(_){}
      }
      return '';
    }
    const player = Array.from(document.querySelectorAll('video, iframe[src*="player"], iframe[src*="youtube"]')).find(el=>visible(el)&&el.getBoundingClientRect().width>220);
    const prose = [...document.querySelectorAll('article p,main p,[itemprop=articleBody] p')].filter(p=>visible(p)&&p.innerText.trim().length>90);
    const videoPath=/\/videos?\//i.test(location.pathname)||document.querySelector('meta[property="og:type"]')?.content?.startsWith('video');
    const playlist=[...document.links].filter(a=>/^\d{1,3}:\d\d$/.test(a.innerText.trim())).length>=3;
    if(videoPath || ((player||playlist)&&prose.length<2)){
      const link=document.createElement('a');link.href=location.href;link.textContent='▶ Watch video on '+location.hostname;
      const card=document.createElement('div');
      const poster=player?.poster||document.querySelector('meta[property="og:image"]')?.content;
      if(/^https:\/\//.test(poster||'')){const pic=document.createElement('img');pic.src=poster;card.append(pic);}
      const row=document.createElement('p');row.append(link);card.append(row);
      return {video:true,html:card.innerHTML};
    }
    const blocked=/to continue reading, become a subscriber|subscribe to (unlock|continue reading|read (the full|this))|sign in to (continue|read the full)|subscription required|this article is behind a paywall/i;
    if([...document.querySelectorAll('dialog[open],[aria-modal=true],form,[class*="paywall"]')].some(el=>visible(el)&&blocked.test(el.innerText)))
      return {error:"Access prompt on page · open the globe to sign in."};
    const candidates = Array.from(document.querySelectorAll("article, [itemprop=articleBody], main, [role=main], .article-body, .field-name-body, .field--name-body, .story-content, .post-content, .article-content, .node-content, body"));
    const noise = /^(?:a\s*\+\s*\|?\s*a\s*\|?\s*a\s*[-−]|listen to (?:this|the) article(?:\s*[\d: ]+)?|reader mode|download pdf version|share this article|advertisement|show all \d+ sections|download article|skip to content|download app|trending|gift a subscription|this article is for subscribers only[.]?)$/i;
    const ignored = 'nav,footer,aside,form,dialog,button,script,style,noscript,select,input,textarea,svg,[role=button],[role=navigation],[role=dialog],.ads,.advertisement,.comments,#comments,.social-share,.share-buttons,.font-size,.related-posts,body>header,[role=menu],[role=banner],.breadcrumb,.breadcrumbs,.trending,.related-stories,.recommended,.donate,.support-us,.navigation,.nav-menu';
    function build(node, parent) {
      if(node.nodeType===3) {parent.append(node.data);return;}
      if(node.nodeType!==1 || node.matches(ignored) || !(node.localName==='img' && !node.hidden && getComputedStyle(node).display!=='none' && node.getAttribute('aria-hidden')!=='true') && !visible(node)) return;
      let tag=node.localName;
      if (['ul','ol','div','section'].includes(tag) && node.children.length>=3 && !node.querySelector('table,blockquote,figure') && node.textContent.length<6000) {
        const links=[...node.querySelectorAll('a')];
        if(links.length>=4 && links.reduce((n,a)=>n+a.textContent.trim().length,0)>node.textContent.trim().length*.8 && !node.querySelector('sup'))return;
      }
      if(tag==='h1') return;
      if(tag==='a' && /^\d{1,3}:\d\d$/.test(node.textContent.trim()) && !node.closest('p'))return;
      if(tag==='math'){
        const span=document.createElement('code');
        span.textContent=node.getAttribute('alttext')||node.querySelector('annotation')?.textContent||node.innerText||node.textContent;
        parent.append(span);return;
      }
      if(tag==='a' && /download pdf|pdf version/i.test(node.textContent))return;
      if(node.textContent.length<140 && noise.test(node.textContent.trim())) return;
      if(tag==='img'){
        if(node.closest('a') && !node.closest('figure, picture') && node.closest('a').querySelector('h2,h3,h4'))return;
        const src=imageURL(node);
        if(!src || (node.naturalWidth>0 && node.naturalWidth<75 && !node.closest('figure,picture') && !node.dataset.src && !node.dataset.original))return;
        const img=document.createElement('img');img.src=src;img.alt=node.alt||'';parent.append(img);return;
      }
      if(tag==='video'||tag==='iframe'){
        const src=node.currentSrc||node.src||node.querySelector('source')?.src;
        if(tag==='iframe'&&!/youtube|vimeo|video|player/i.test(src||''))return;
        const link=document.createElement('a');link.href=/^https:/.test(src)?src:location.href;
        link.textContent='▶ Watch video';const p=document.createElement('p');p.append(link);parent.append(p);return;
      }
      if(tag==='b') tag='strong';
      if(tag==='i') tag='em';
      if(!/^(p|br|hr|h[234]|blockquote|pre|code|em|strong|sub|sup|ul|ol|li|a|figure|figcaption|table|caption|thead|tbody|tfoot|tr|th|td)$/.test(tag))
        tag=node.matches('div,section')&&!node.querySelector('div,section,p,table,ul,ol,blockquote,h2,h3,figure')?'p':'span';
      const out=document.createElement(tag);
      if(tag==='a' && /^https?:/.test(node.href))out.href=node.href;
      if(tag==='td'||tag==='th')for(const key of ['colspan','rowspan'])if(node.hasAttribute(key))out.setAttribute(key,node.getAttribute(key));
      for(const child of node.childNodes)build(child,out);
      if(tag==='span')parent.append(...Array.from(out.childNodes));else parent.append(out);
    }
    const ranked=candidates.filter(r=>r!==document.body && visible(r)).map(r=>{
      const score=Array.from(r.querySelectorAll('p')).reduce((sum,p)=>sum+(p.closest(ignored)?0:p.innerText.trim().length),0);
      return {r,score:score*(r.matches('[itemprop=articleBody],.article-body,.field-name-body,.field--name-body,.story-content,.post-content,.article-content')?1.4:r.matches('article')?1.2:1)};
    }).sort((a,b)=>b.score-a.score);
    for(const root of [...ranked.map(x=>x.r),document.body]){
      const box=document.createElement('div');
      for(const n of root.childNodes) build(n,box);
      for(const n of box.querySelectorAll('p,h2,h3,h4,li'))if(noise.test(n.textContent.trim()))n.remove();
      const donation=/your support will ensure EPW|every contribution is valuable for our future|we rely on your support to continue|the EPW produces independent|EPW has never shied away|^support us$/i;
      for(const n of box.querySelectorAll("p,h2,h3,h4,strong"))if(donation.test(n.textContent.trim()))n.remove();
      if(donation.test(box.textContent)||blocked.test(box.textContent))continue;
      const paras=[...box.querySelectorAll("p")].filter(p=>p.textContent.trim().length>55 && !/^\d+:\d+$/.test(p.textContent.trim()));
      if(paras.length<2 && !paras.some(p=>p.textContent.trim().length>=300))continue;
      if(paras.reduce((a,p)=>a+p.textContent.length,0)<240)continue;
      const seen=new Set();
      for(const img of box.querySelectorAll("img")){if(seen.has(img.src))img.remove();else seen.add(img.src);}
      const hero=document.querySelector('meta[property="og:image"]')?.content;
      if(!seen.size && hero && /^https:\/\//.test(hero)&&!/logo|placeholder|default[-_]image/i.test(hero)){
        const img=document.createElement('img');img.src=hero;box.prepend(img);
      }
      const pdf=Array.from(document.links).find(a=>visible(a)&&/^https:/.test(a.href)&&(/download pdf|pdf version/i.test(a.innerText)||/\.pdf($|\?)/i.test(a.href)));
      if(pdf){const link=document.createElement("a");link.href=pdf.href;link.textContent="Open original PDF";const p=document.createElement("p");p.append(link);box.append(p);}
      if(box.innerHTML.length>180000)return {error:'Article too large for reader transfer.'};
      return {html:box.innerHTML};
    }
    return {error:'No readable article yet. Wait for the page to finish loading.'};
  }
  let tries = 0;
  function connect() {
    if (++tries > 8) return;
    let port;
    try { port = browser.runtime.connectNative("readyou_article"); }
    catch (_) { setTimeout(connect, 700); return; }
    port.onDisconnect.addListener(() => setTimeout(connect, 750));
    port.onMessage.addListener(async message => {
    if (message.action !== "capture" || typeof message.token !== "string") return;
    try {
      for(const img of [...document.images].slice(0,50))if(!img.closest('nav,footer,aside') && img.loading==='lazy')img.loading='eager';
      await new Promise(resolve=>setTimeout(resolve,650));
      let previous = "";
      for (let pass = 0; pass < 6; pass++) {
        const result = capture();
        const fingerprint = result.html;
        if (result.error || previous === fingerprint) {
          port.postMessage({token:message.token, ...result});
          return;
        }
        previous = fingerprint;
        await new Promise(resolve => setTimeout(resolve, 550));
      }
      port.postMessage({token:message.token,error:"Article still changing. Try again once loaded."});
    }
    catch (_) { port.postMessage({token:message.token,error:"Unable to read the current page."}); }
  });
  }
  connect();
  window.addEventListener("pageshow", event => { if (event.persisted) { tries = 0; connect(); } });
})();
