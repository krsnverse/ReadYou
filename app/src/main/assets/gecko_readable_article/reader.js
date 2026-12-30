(() => {
  // No network requests, cookies, hidden content, or page scripts are accessed.
  const port = browser.runtime.connectNative("readyou_article");
  const limit = 90000;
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
    if (/subscribe to (unlock|continue reading|read (the full|this))|sign in to (continue|read the full)|already a subscriber|subscription required|this article is (for subscribers|behind a paywall)/i.test(pageText) ||
        Array.from(document.querySelectorAll("dialog[open], [aria-modal=true]")).some(visible)) {
      return {error:"The page asks for access or has an open dialog. Sign in and open the article first."};
    }
    const candidates = Array.from(document.querySelectorAll("article, [itemprop=articleBody], main, [role=main]"));
    let best = [];
    let bestSize = 0;
    for (const root of candidates) {
      if (!visible(root)) continue;
      const blocks = [];
      let size = 0;
      for (const el of root.querySelectorAll("p, h2, h3, h4, blockquote, li")) {
        if (!visible(el) || el.querySelector("p, h2, h3, h4, blockquote, li")) continue;
        const text = el.innerText.trim();
        if (!text) continue;
        if (size + text.length > limit) break;
        blocks.push({tag:el.tagName.toLowerCase(),text});
        size += text.length;
      }
      if (size > bestSize) { best = blocks; bestSize = size; }
    }
    if (bestSize < 500 || best.filter(b => b.tag === "p").length < 3) {
      return {error:"No substantial readable article was found on this page."};
    }
    return {blocks:best};
  }
  port.onMessage.addListener(message => {
    if (message.action !== "capture" || typeof message.token !== "string") return;
    try { port.postMessage({token:message.token, ...capture()}); }
    catch (_) { port.postMessage({token:message.token,error:"Unable to read the current page."}); }
  });
})();
