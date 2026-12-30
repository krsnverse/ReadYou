# Experimental GeckoView browser

This branch adds an optional embedded Gecko engine; existing native article rendering,
FreshRSS synchronization and other browser options remain unchanged.

## Smoke test

1. Build the GitHub flavor with the existing Build Commit workflow and install the APK.
2. Open an article that has an original HTTP(S) URL. Reveal the reading toolbar and
   tap the globe icon (Open in GeckoView).
3. Confirm the original website loads inside Read You and that Close returns to the reader.
4. Open example.org via Browser menu > Script test. A green success message should appear
   inside the page, demonstrating that a bundled WebExtension content script ran.
5. Try reload/stop, editable address, Back, Forward from the overflow menu, and Close. Verify the browser chrome matches dark/light settings and does not overlap system bars.
6. Optionally choose Settings > Interaction > External links > App when link is clicked >
   Open in GeckoView. Normal article links now use the embedded browser.
7. Verify FreshRSS reading, unread state and synchronization still work.

## Scope and limitations

- This is an experimental single-window browser. Browser UI features including popup
  windows, per-site permissions, downloads, advanced authentication and extension UI
  still require implementation or testing.
- Browser menu > Add-ons offers Mozilla-signed uBlock Origin and Violentmonkey packages, with permission prompts, settings pages, enable/disable, and removal. Add-on UI compatibility requires device testing. No standalone `.user.js` importer or automatic third-party mirror redirect is bundled.
- Account cookies belong to this embedded runtime, not an external browser.
  A website subscription or login is still necessary wherever required by the website.
- GeckoView is included in the APK, so download size will increase substantially.
- This branch preserves the existing application ID, so installation can update the
  baseline build if the signing key matches. Keep a copy of the unmodified APK.

This branch uses compile SDK 37.2, Android Gradle Plugin 9.2, Gradle 9.4.1 and the
legacy DSL opt-out flags to support the current GeckoView release. The minimum and
target Android versions remain unchanged.

## Authenticated native article mode (experimental)

Open an RSS item's globe button. Sign in normally on the publisher or through your institution and return to the original publisher's article. In the browser overflow menu choose **Read in Read You**. The bundled extension sends only rendered article text and headings to the native reader when explicitly asked, without cookies, hidden markup, background requests, or external service transfers. The result is in-memory for the current item and does not overwrite the feed or cache. This first iteration does not transfer images or links, and requires HTTPS and the original publisher host (with optional www). It does not attempt to extract from third-party mirrors or pages asking for a subscription/login. The exact JMI EPW institutional proxy (`www-epw-in.jmi.mapmyaccess.com`) is also accepted when the article path and query match the original EPW URL. Other proxy hosts and complex popup SSO require more work. Normal Gecko cookies remain in the app profile; publisher session expiry still applies.

Smoke tests:
- open a freely accessible original article, choose Read in Read You, verify native typography and toolbar;
- toggle RSS preview, switch articles, verify no stale content;
- try a page with a subscription prompt, verify native preview remains unchanged;
- try normal institutional login, reopen after closing the app, verify session behavior;
- install and disable uBO using Add-ons; separately install Violentmonkey, check settings page and a harmless script; do not enable broad access without reviewing permissions.

## Reader navigation and file picker follow-up

- The article headline, native body links and WebView-rendered body links now share the reader's GeckoView routing rather than opening the separate browser. Exact article links retain the current article result callback; links to other pages are regular embedded browser sessions and cannot replace the current item.
- Reader toolbar auto-hide defaults off for unset preferences. Explicit existing settings remain unchanged, and toolbar scroll state resets per article. Only user-driven scrolling can hide the toolbar.
- Gecko file inputs now use the Android Storage Access Framework for user-approved single/multiple file selection, including add-on settings. No broad storage permission is requested; folder selection is not supported in this milestone.

Device checks: tap article headline, Continue reading and globe; verify all open embedded Gecko. Test both native and WebView content renderers, and swipe forward/back between short and long articles. Try add-on import with a harmless local script file and cancel the file picker as a separate test. Confirm normal FreshRSS sync and existing settings are retained.

### Institutional EPW reader transfer

Open an EPW article from the feed, wait for the existing redirect and normal JMI login to finish, then select **Read in Read You** in Gecko's overflow menu. Verify that the full visible article text appears in the native reader. The bridge will reject unrelated article paths, login pages, other publishers, and non-HTTPS proxy pages. This is an explicit local transfer, not automated crawling or a server-side session export; images and rich formatting remain a separate improvement.
