(() => {
  // No network requests, cookies, hidden content, or page scripts are accessed.
  
  const limit = 2000000;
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
  const words = n => n.textContent.replace(/\s+/g,' ').trim();
  const related = /^(?:also read|read also|related stories|recommended stories|you may also like|explore more|recommended for you|more from (?:bloomberg|the hindu|the times of india|toi|the indian express|mint|livemint|ft|reuters|the economist|the washington post|the new york times))\s*[:|–—-]?$/i;
  function extra(node) {
    if(!node.matches('div,section,p,a,li,span,article') || node.textContent.length>750 ||
       node.querySelector('table,blockquote,math,sup,video,code,figcaption') || node.closest('figure,table,pre,blockquote')) return false;
    const t=words(node);
    const links=node.matches('a')?[node]:[...node.querySelectorAll('a')];
    const label=/^(?:also read|read also|you may also like|explore more)\s*[:|–—-]\s*/i;
    if(links.length && (label.test(t) || /^also read/i.test(words(node.firstElementChild||node)) && node.querySelector('img') || /(?:^|[\s_-])(?:also[-_]?read|related[-_]?(?:card|article|story)|read[-_]?more[-_]?card|recommended[-_]?(?:article|story)|social[-_]?share)(?:[\s_-]|$)/i.test(node.className)) &&
       links.map(words).join('').length >= t.replace(label,'').length*.75) return true;
    if(node.matches('a') && /^(?:open in app|add toi as preferred.*|follow us on social media|share|live|comments|newsletter)$/i.test(t))return true;
    if(node.matches('p,div') && links.length && /^(?:if you like chatting with us,? check out the odd lots discord|enjoying odd lots\?|you have exclusive access to other subscriber-only newsletters)/i.test(t) && t.length<230)return true;
    return false;
  }

  function polish(box) {
    const rows=[...box.children];
    const authors=[...document.querySelectorAll('meta[name="author"],[rel="author"],[itemprop="author"]')].map(n=>n.content||words(n)).filter(Boolean);
    let prose=0, promo=false;
    for(let i=0;i<rows.length;i++){
      const n=rows[i], t=words(n);
      if(n.matches('table,pre,blockquote,figure,figcaption,code') || n.querySelector('sup,code,table,video,a[href*=".pdf" i]') || /^▶/.test(t)){promo=false;continue;}
      const links=[...n.querySelectorAll('a')];
      const cards=links.length && links.map(words).join('').length>t.length*.72;
      const next=rows.slice(i+1,i+6).map(words).join(' ');
      if(prose && ((/^comments$/i.test(t) && /be the first to share a thought|end of article/i.test(next)) ||
        (/^end of article$/i.test(t) && /latest mobiles|follow us on social media|hot picks/i.test(next)) ||
        (/^zero hour$/i.test(t) && /^a political story of public importance.*you may also like/i.test(next)))) promo=true;
      if(related.test(t) && !n.querySelector('img')){
        promo=!!prose;
        n.remove();continue;
      }
      if(promo && (cards || (n.matches('ul,ol') && /across the globe/i.test(words(rows[i-1]||n)) && links.length>=2) || (!t && n.querySelector('img')) || /^(?:comments|end of article|be the first to share a thought.*|latest mobiles|featured in .+|more mobiles.*|photostories|hot picks|explore every corner|across the globe|zero hour|a political story of public importance|enjoying odd lots\?.*|you have exclusive access to other subscriber-only newsletters.*)$/i.test(t) ||
          (n.matches('ul,ol') && links.length>=3 && /markets daily|newsletters|ceo briefing/i.test(t)))){n.remove();continue;}
      if(t)promo=false;
      if(prose<2 && t.length<180 && !n.querySelector('img')){
        const by=t.replace(/^(?:by|edited by)\s+/i,'');
        const names=links.map(words).filter(Boolean);
        if(by && authors.some(a=>a.toLowerCase()===by.toLowerCase()) ||
           (/^by /i.test(t) && names.length && names.join(' and ')===by) ||
           /^.{2,70}\s*\/\s*timesofindia\.com\s*\/\s*\w+ \d+, \d{4}/i.test(t) ||
           /^(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]* \d{1,2}, \d{4}(?: at \d{1,2}:\d\d (?:am|pm) [a-z0-9+:.-]+)?$/i.test(t) ||
           /^(?:share|comments|open in app)$/i.test(t)){n.remove();continue;}
      }
      if(n.matches('p') && t.length>70 && !cards)prose++;
    }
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
    const blocked=/to continue reading, become a subscriber|subscribe to (unlock|continue reading|read (the full|this))|sign in to (continue|read the full)|subscription required|this article is behind a paywall/i;
    if([...document.querySelectorAll('dialog[open],[aria-modal=true],form,[class*="paywall"]')].some(el=>visible(el)&&blocked.test(el.innerText)))
      return {error:"Access prompt on page · open the globe to sign in."};
    if (/are you a robot|just a moment|verify you are human/i.test(document.title+' '+document.querySelector('h1')?.innerText) &&
        /captcha|verifying|security verification|challenge/i.test(document.body.innerText.slice(0,1500)))
      return {error:'Verification required · open the publisher in your browser.'};
    const candidates = Array.from(document.querySelectorAll("article, [itemprop=articleBody], main, [role=main], .article-body, .field-name-body, .field--name-body, .story-content, .post-content, .article-content, .node-content, body"));
    const noise = /^(?:a\s*\+\s*\|?\s*a\s*\|?\s*a\s*[-−]|listen to (?:this|the) article(?:\s*[\d: ]+)?|reader mode|download pdf version|share this article|advertisement|show all \d+ sections|download article|skip to content|download app|trending|gift a subscription|this article is for subscribers only[.]?)$/i;
    const ignored = 'nav,footer,aside,form,dialog,button,script,style,noscript,select,input,textarea,svg,[role=button],[role=navigation],[role=dialog],.ads,.advertisement,.comments,#comments,.social-share,.share-buttons,.font-size,.related-posts,.read-next,.related-articles,.recommendations,[role=complementary]:not(:has(figure,table,math)),body>header,[role=menu],[role=banner],.breadcrumb,.breadcrumbs,.trending,.related-stories,.recommended,.donate,.support-us,.navigation,.nav-menu';
    function build(node, parent) {
      if(node.nodeType===3) {parent.append(node.data);return;}
      if(node.nodeType!==1 || node.matches(ignored) || !(node.localName==='img' && !node.hidden && getComputedStyle(node).display!=='none' && node.getAttribute('aria-hidden')!=='true') && !visible(node)) return;
      let tag=node.localName;
      if(extra(node))return;
      if(node.matches('ul,ol,div,section,details') && node.textContent.length<2000 &&
         node.querySelector('a') && !node.querySelector('table,blockquote,figure,sup') &&
         (/^(?:table of )?contents\s*\d*/i.test(words(node)) || node.matches('.toc,[role="doc-toc"],.table-of-contents')) &&
         ![...node.querySelectorAll('p')].some(p=>!p.querySelector('a') && words(p).length>60))return;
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
      if(node.textContent.length<140 && noise.test(node.textContent.trim())) return;
      if(tag==='img'){
        if(node.closest('a') && !node.closest('figure, picture') && node.closest('a').querySelector('h2,h3,h4'))return;
        const src=imageURL(node);
        const box=node.getBoundingClientRect();
        const portrait=/avatar|head[-_ ]?shot|author[-_ ]?(photo|image|pic)|byline|profile[-_ ]?(pic|photo)|\/staff\/|\/authors?\//i;
        const area=node.closest('[rel=author],[itemprop=author],a[href*="/author/"],a[href*="/by/"],[class*="byline" i],[class*="avatar" i],[class*="author-photo" i]');
        const tinySquare=box.width>0 && box.width<=128 && Math.abs(box.width-box.height)<8;
        if(!node.closest('table,math,figure:has(figcaption)') &&
           (area || portrait.test([node.className,node.alt,src].join(' ')) ||
            (tinySquare && (parseFloat(getComputedStyle(node).borderTopLeftRadius)>=25 ||
             /^by\s/i.test(words(node.parentElement?.parentElement||node))))))return;
        if(!node.closest('figure,table,math,sup,sub') && !/equation|chart|graph|formula|diagram|map\b/i.test(node.alt+' '+src)){
          const w=node.getBoundingClientRect().width;
          if(/add toi as preferred|gadgets now logo|^gadgets now\s+https|add-toi|preferred_source|preferred[-_]source|gadgetsnow[-_]logo|author[-_]avatar/i.test(node.alt+' '+src) ||
             (w>0 && w<155 && node.closest('a') && !node.closest('p') && !node.alt))return;
        }
        if(!src || (node.naturalWidth>0 && node.naturalWidth<75 && !node.alt && !node.closest('figure,picture,table,math,sup,sub,p') && !node.dataset.src && !node.dataset.original))return;
        const img=document.createElement('img');img.src=src;img.alt=node.alt||'';parent.append(img);return;
      }
      if(tag==='video'||tag==='iframe')return;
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
      // Discount linked cards and prefer connected runs of editorial paragraphs.
      let score=0, run=0;
      for(const p of r.querySelectorAll('p')){
        if(p.closest(ignored)||!visible(p))continue;
        const length=words(p).length;
        const linked=[...p.querySelectorAll('a')].reduce((s,a)=>s+words(a).length,0);
        if(length<35 || linked>length*.7){run=0;continue;}
        score+=Math.min(700,length)+Math.min(4,run++)*35;
      }
      if(r.matches('main,[role=main]')&&r.querySelectorAll('article').length>1)score*=.25;
      return {r,score:score*(r.matches('[itemprop=articleBody],.article-body,.field-name-body,.field--name-body,.story-content,.post-content,.article-content')?1.4:r.matches('article')?1.2:1)};
    }).sort((a,b)=>b.score-a.score);
    for(const root of [...ranked.map(x=>x.r),document.body]){
      const box=document.createElement('div');
      for(const n of root.childNodes) build(n,box);
      for(const n of box.querySelectorAll('p,h2,h3,h4,li'))if(noise.test(n.textContent.trim()))n.remove();
      polish(box);
      const donation=/your support will ensure EPW|every contribution is valuable for our future|we rely on your support to continue|the EPW produces independent|EPW has never shied away|^support us$/i;
      for(const n of box.querySelectorAll("p,h2,h3,h4,strong"))if(donation.test(n.textContent.trim()))n.remove();
      if(donation.test(box.textContent)||blocked.test(box.textContent))continue;
      const paras=[...box.querySelectorAll("p")].filter(p=>p.textContent.trim().length>55 && !/^\d+:\d+$/.test(p.textContent.trim()));
      const editorial=root.matches('article,[itemprop=articleBody],.article-body,.article-content,.story-content');
      const size=paras.reduce((a,p)=>a+p.textContent.length,0);
      if(size<(editorial?150:240) || (!editorial && paras.length<2 && size<300))continue;
      const seen=new Set();
      for(const img of box.querySelectorAll("img")){if(seen.has(img.src))img.remove();else seen.add(img.src);}
      const hero=document.querySelector('meta[property="og:image"]')?.content;
      if(!seen.size && hero && /^https:\/\//.test(hero)&&!/logo|placeholder|default[-_]image/i.test(hero)){
        const img=document.createElement('img');img.src=hero;box.prepend(img);
      }
      const canonical=document.querySelector('meta[name="citation_pdf_url" i]')?.content;
      const pdf=Array.from(document.links).find(a=>visible(a)&&/^https:/.test(a.href)&&
        (a.href===canonical || (/(^|\.)epw\.in$/i.test(location.hostname) && a.hostname.endsWith('epw.in') &&
        /^(download (article )?pdf|pdf version|view pdf)$/i.test(words(a)) && !a.closest('aside,footer,nav,.references'))));
      if(pdf){
        let link=[...box.querySelectorAll('a')].find(a=>a.href===pdf.href);
        if(!link){link=document.createElement('a');link.href=pdf.href;const p=document.createElement('p');p.append(link);box.append(p);}
        link.textContent="Open original PDF";
        link.title="Publisher article PDF";
      }
      if(box.innerHTML.length>limit)return {error:'Long document. Use the publisher’s PDF or read in the browser.'};
      return {html:box.innerHTML};
    }
    return {error:'No readable article found. Open the site or retry.'};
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
      const toi=/(^|\.)timesofindia\.indiatimes\.com$/i.test(location.hostname);
      if(toi && message.background){
        const y=window.scrollY;
        try {
          for(const offset of [450,1150,2100]){
            window.scrollTo({top:y+offset,behavior:'instant'});
            await new Promise(resolve=>setTimeout(resolve,220));
          }
        } finally { window.scrollTo({top:y,behavior:'instant'}); }
      }
      let previous = "";
      for (let pass = 0; pass < 6; pass++) {
        const result = capture();
        const fingerprint = result.html?.replace(/<img[^>]*>/gi,'');
        if (result.error?.startsWith('No readable') && pass<(toi?5:3)) {
          await new Promise(resolve=>setTimeout(resolve,650));
          continue;
        }
        if (result.error || previous === fingerprint || (toi && pass===5 && fingerprint)) {
          port.postMessage({token:message.token, ...result});
          return;
        }
        previous = fingerprint;
        await new Promise(resolve => setTimeout(resolve, document.readyState==='complete' && fingerprint.length>1600 ? 100 : 350));
      }
      port.postMessage({token:message.token,error:"Article still changing. Try again once loaded."});
    }
    catch (_) { port.postMessage({token:message.token,error:"Unable to read the current page."}); }
  });
  }
  connect();
  window.addEventListener("pageshow", event => { if (event.persisted) { tries = 0; connect(); } });
})();
