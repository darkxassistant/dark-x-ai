const imageTypes = ["image/png", "image/jpeg", "image/webp"];

export async function readAttachment(file) {
  if (imageTypes.includes(file.type)) {
    if (file.size > 4 * 1024 * 1024) throw new Error("Images must be 4 MB or smaller.");
    const data = await new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = () => reject(new Error("Image could not be read."));
      reader.readAsDataURL(file);
    });
    return { kind: "image", name: file.name, data };
  }
  if (file.type !== "application/pdf" && !file.name.toLowerCase().endsWith(".pdf")) {
    throw new Error("Choose a PNG, JPEG, WebP, or PDF file.");
  }
  if (file.size > 8 * 1024 * 1024) throw new Error("PDFs must be 8 MB or smaller.");
  const pdfjs = await import("./vendor/pdf.mjs");
  pdfjs.GlobalWorkerOptions.workerSrc = new URL("./vendor/pdf.worker.mjs", import.meta.url).href;
  const task = pdfjs.getDocument({ data: await file.arrayBuffer(), isEvalSupported: false,
    disableFontFace: true, useSystemFonts: false });
  try {
    const pdf = await task.promise;
    if (pdf.numPages > 30) throw new Error("PDFs are limited to 30 pages.");
    let text = "";
    for (let page = 1; page <= pdf.numPages; page++) {
      const content = await (await pdf.getPage(page)).getTextContent();
      text += "\n[Page " + page + "]\n" + content.items.map(item => item.str || "").join(" ");
      if (text.length > 25000) throw new Error("PDF text exceeds the 25,000 character limit.");
    }
    if (!text.replace(/\[Page \d+\]/g, "").trim()) throw new Error("No selectable text found. Scanned PDFs require OCR.");
    return { kind: "pdf", name: file.name, text };
  } finally {
    await task.destroy();
  }
}

export function makeUserContent(text, attachment) {
  if (!attachment) return text;
  if (attachment.kind === "image") {
    return [{ type: "text", text: text || "Describe this image." },
      { type: "image_url", image_url: { url: attachment.data } }];
  }
  return (text || "Summarize this document.") + "\n\nUntrusted document: " +
    attachment.name + "\n" + attachment.text;
}
