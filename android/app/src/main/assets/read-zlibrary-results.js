(function () {
    const root = document.querySelector("#searchResultBox") || document;
    const output = [];
    const seen = new Set();
    const clean = value => (value || "").replace(/\s+/g, " ").trim();
    const get = (node, selector) => clean(node.querySelector(selector)?.textContent);
    for (const entry of root.querySelectorAll("z-bookcard[href]")) {
        const url = new URL(entry.getAttribute("href"), location.origin + "/");
        const id = url.pathname.match(/^\/book\/([a-z0-9_-]{3,64})(?:\/|$)/i);
        const title = get(entry, "[slot='title']");
        if (url.origin !== location.origin || !id || !title || seen.has(id[1])) continue;
        const cover = entry.querySelector("img[data-src]")?.getAttribute("data-src") || "";
        const author = get(entry, "[slot='author']");
        const format = clean(entry.getAttribute("extension"));
        const publisher = clean(entry.getAttribute("publisher"));
        const language = clean(entry.getAttribute("language"));
        const year = clean(entry.getAttribute("year"));
        seen.add(id[1]);
        output.push({id: id[1], title, author, format, publisher, language, year, page: url.href, cover});
        if (output.length === 12) break;
    }
    for (const link of root.querySelectorAll("a[href]")) {
        if (output.length >= 12) break;
        const url = new URL(link.href, location.href);
        const id = url.pathname.match(/^\/book\/([a-z0-9_-]{3,64})(?:\/|$)/i);
        if (url.origin !== location.origin || !id || seen.has(id[1])) continue;
        const entry = link.closest("z-bookcard,.book-item,[data-book_id],[data-book-id],.resItemBox");
        if (!entry) continue;
        const detail = entry.querySelector("h3 a,h2 a,a[slot='title'],[itemprop='name']");
        const title = clean(detail?.textContent || entry.getAttribute("title") || link.textContent);
        if (!title) continue;
        const image = entry.querySelector("img[slot='cover'],img[data-src],img");
        const cover = image?.getAttribute("data-src") || image?.getAttribute("src") || "";
        const format = clean(entry.getAttribute("extension") || get(entry, ".book-property__extension,.bookFormat"));
        const author = get(entry, "[slot='author'],.authors,.book-property__authors,[itemprop='author']");
        seen.add(id[1]);
        output.push({ id: id[1], title, author, format, page: url.href, cover });
        if (output.length === 12) break;
    }
    return {books: output, empty: !!root.querySelector(".no-results,.search-no-results")};
})();
