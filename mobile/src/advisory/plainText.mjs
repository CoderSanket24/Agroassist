// The mobile text components and the speech engine both expect plain text.
export function plainText(text) {
  return text?.replace(/\*\*([^*\n]+)\*\*/g, '$1');
}

// The server supplies the warning in the answer language, even for reopened history entries.
export function spokenAnswer(response) {
  return response.generalAi ? response.whyThisAdvice + ' ' + response.answer : response.answer;
}
