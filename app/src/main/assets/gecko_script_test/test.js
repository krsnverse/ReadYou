(() => {
    "use strict";
    if (location.origin !== "https://example.org" ||
        document.getElementById("readyou-gecko-test")) return;
    const marker = document.createElement("div");
    marker.id = "readyou-gecko-test";
    marker.textContent = "Read You: GeckoView content script executed successfully.";
    Object.assign(marker.style, {
        position: "fixed", bottom: "16px", left: "12px", right: "12px",
        padding: "12px", background: "#17663f", color: "#ffffff",
        font: "bold 15px system-ui", borderRadius: "8px", zIndex: "2147483647",
        pointerEvents: "none"
    });
    document.body.appendChild(marker);
})();
