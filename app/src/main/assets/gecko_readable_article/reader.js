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
    const pageText = (document.body?.innerText || "").slice(0, 200000);
    if (/to continue reading, become a subscriber|subscribe to (unlock|continue reading|read (the full|this))|sign in to (continue|read the full)|already a subscriber|subscription required|this article is (for subscribers|behind a paywall)/i.test(pageText) ||
        Array.from(document.querySelectorAll("dialog[open], [aria-modal=true]")).some(visible)) {
      return {error:"The page asks for access or has an open dialog. Sign in and open the article first."};
    }
    const player = Array.from(document.querySelectorAll('video, iframe[src*="player"], iframe[src*="youtube"]')).find(el=>visible(el)&&el.getBoundingClientRect().width>220);
    if(player && (/\/videos?\//i.test(location.pathname) || !Array.from(document.querySelectorAll('article p,main p')).some(p=>p.innerText.length>160)))
      return {error:"Video page · tap the headline to play",video:true};
    const candidates = Array.from(document.querySelectorAll("article, [itemprop=articleBody], main, [role=main], .article-body, .field-name-body, .field--name-body, .story-content, .post-content, .article-content, .node-content, body"));
    const noise = /^(?:a\s*\+\s*\|?\s*a\s*\|?\s*a\s*[-−]|listen to (?:this|the) article(?:\s*[\d: ]+)?|reader mode|download pdf version|share this article|advertisement|show all \d+ sections|download article|skip to content)$/i;
    const ignored = 'nav,footer,aside,form,dialog,button,script,style,noscript,select,input,textarea,svg,[role=button],[role=navigation],[role=dialog],.ads,.advertisement,.comments,#comments,.social-share,.share-buttons,.font-size,.newsletter,.related-posts';
    function build(node, parent) {
      if(node.nodeType===3) {parent.append(node.data);return;}
      if(node.nodeType!==1 || node.matches(ignored) || !visible(node)) return;
      let tag=node.localName;
      if(tag==='h1') return;
      if(tag==='math'){
        const span=document.createElement('code');
        span.textContent=node.getAttribute('alttext')||node.querySelector('annotation')?.textContent||node.innerText||node.textContent;
        parent.append(span);return;
      }
      if(tag==='a' && /download pdf|pdf version/i.test(node.textContent))return;
      if(node.textContent.length<140 && noise.test(node.textContent.trim())) return;
      if(tag==='img'){
        const src=node.currentSrc||node.dataset.src||node.src;
        if(!/^https:/.test(src)||node.width<90||/logo|banner|advertisement/i.test(src))return;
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
      if(box.textContent.trim().length<300||box.querySelectorAll('p').length<2)continue;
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
