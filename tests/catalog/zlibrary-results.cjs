const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const file = path.join(__dirname, "../../android/app/src/main/assets/read-zlibrary-results.js");
const script = fs.readFileSync(file, "utf8");
const site = new URL("https://z-lib.sk/s/" + encodeURIComponent("我胆小如鼠"));

function card(href, title, download = "") {
    const attributes = {href, download, extension: "epub", publisher: "样本出版社", year: "2019"};
    return {
        getAttribute: key => attributes[key] || null,
        querySelector: selector => {
            if (selector === "[slot='title']") return {textContent: title};
            if (selector === "[slot='author']") return {textContent: "余华"};
            return null;
        }
    };
}

const cards = [
    card("/book/Abc42Q/example.html", "我胆小如鼠", "/dl/Abc42Q"),
    card("/book/Abc42Q/example.html", "重复书目"),
    card("/book/410117/legacy-key/example.html", "旧版", "https://unrelated.example/dl/410117"),
    card("https://unrelated.example/book/Abc43Q/example.html", "外部连接")
];
const root = {
    querySelector: () => null,
    querySelectorAll: selector => selector === "z-bookcard[href]" ? cards : []
};
const document = {querySelector: selector => selector === "#searchResultBox" ? root : null};
const result = JSON.parse(JSON.stringify(vm.runInNewContext(script, {URL, location: site, document})));
assert.deepEqual(result.books.map(book => book.id), ["Abc42Q", "410117"]);
assert.equal(result.books[0].title, "我胆小如鼠");
assert.equal(result.books[0].author, "余华");
assert.equal(result.books[0].format, "epub");
assert.equal(result.books[0].page, "https://z-lib.sk/book/Abc42Q/example.html");
assert.equal(result.books[0].download, "https://z-lib.sk/dl/Abc42Q");
assert.equal(result.books[1].download, "");
console.log("PASS Z-Library book links, editions, and same-site filtering");
