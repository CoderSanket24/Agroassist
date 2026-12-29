// The mobile text components and the speech engine both expect plain text.
export function plainText(text) {
  return text?.replace(/\*\*([^*\n]+)\*\*/g, '$1');
}
