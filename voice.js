export function startDictation(onText, onEnd, onError) {
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Recognition) throw new Error("Speech input is unavailable in this browser.");
  const recognition = new Recognition();
  recognition.lang = navigator.language || "en-US";
  recognition.interimResults = false;
  recognition.onresult = event => onText(Array.from(event.results)
    .map(result => result[0].transcript).join(" "));
  recognition.onerror = event => onError(event.error === "not-allowed"
    ? "Microphone permission was denied." : "Speech input failed: " + event.error);
  recognition.onend = onEnd;
  recognition.start();
  return recognition;
}

export function speak(text, onEnd) {
  if (!("speechSynthesis" in window)) throw new Error("Speech output is unavailable in this browser.");
  window.speechSynthesis.cancel();
  const utterance = new SpeechSynthesisUtterance(text);
  const language = localStorage.getItem("dxr.speechLanguage") || "auto";
  if (language !== "auto") utterance.lang = language;
  utterance.rate = Number(localStorage.getItem("dxr.speechRate") || "1");
  if (typeof onEnd === "function") utterance.onend = onEnd;
  window.speechSynthesis.speak(utterance);
}

export function stopSpeaking() {
  window.speechSynthesis?.cancel();
}
