import { marked } from "./vendor/marked.mjs";
import DOMPurify from "./vendor/purify.mjs";

export function renderMarkdown(target, text) {
  const fragment = DOMPurify.sanitize(marked.parse(text, { async: false }), {
    RETURN_DOM_FRAGMENT: true,
    FORBID_TAGS: ["img", "style", "iframe", "form", "input"],
    FORBID_ATTR: ["style"]
  });
  for (const link of fragment.querySelectorAll("a")) {
    link.target = "_blank";
    link.rel = "noopener noreferrer";
  }
  target.replaceChildren(fragment);
  for (const code of target.querySelectorAll("pre code")) {
    try { window.hljs?.highlightElement(code); } catch { /* Unknown language */ }
    const copy = document.createElement("button");
    copy.className = "text-button code-copy";
    copy.textContent = "Copy code";
    copy.addEventListener("click", async () => {
      try { await navigator.clipboard.writeText(code.textContent); copy.textContent = "Copied"; }
      catch { copy.textContent = "Copy unavailable"; }
    });
    code.parentElement.after(copy);
  }
}
