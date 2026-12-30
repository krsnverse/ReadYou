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
    const candidates = Array.from(document.querySelectorAll("article, [itemprop=articleBody], main, [role=main], .article-body, .field-name-body, .field--name-body, .story-content, .post-content, .article-content, .node-content, body"));
    let best = [];
    let bestSize = 0;
    for (const root of candidates) {
      if (root === document.body && bestSize >= 300) continue;
      if (root !== document.body && !visible(root)) continue;
      const blocks = [];
      let size = 0;
      for (const el of root.querySelectorAll("p, h2, h3, h4, blockquote, li, img, figcaption, pre, tr, div, span")) {
        if (el.closest("header,.advertisement,.ads,.comments,#comments,.social-share,[role=banner]")) continue;
        if (el.matches("div,span") && (el.closest("p,li,blockquote,h2,h3,h4,td,th,figcaption,pre") || el.querySelector("div,p,li,h2,h3,h4,blockquote,table") || el.textContent.trim().length < 85 || (el.matches("span") && el.parentElement.matches("div")))) continue;
        if (!visible(el) || el.querySelector("p, h2, h3, h4, blockquote, li")) continue;
        if (el.matches("img")) {
          const src = el.currentSrc || el.src;
          if (el.width >= 100 && /^https:/.test(src) && src.length < 2048 && !/logo|banner|advertisement/i.test(src))
            blocks.push({tag:"img",text:src});
          continue;
        }
        const text = el.innerText.trim();
        if (!text) continue;
        if (size + text.length > limit) return {error:"Article exceeds the transfer limit. Continue in browser."};
        blocks.push({tag:el.matches("div,span,li,tr")?"p":el.matches("figcaption")?"em":el.tagName.toLowerCase(),text:el.matches("li")?"• "+text:text});
        size += text.length;
      }
      if (size > bestSize) { best = blocks; bestSize = size; }
    }
    if (bestSize < 300 || best.filter(b => b.tag === "p").length < 2) {
      return {error:"No substantial readable article was found on this page."};
    }
    return {blocks:best};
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
        const fingerprint = JSON.stringify(result.blocks);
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
