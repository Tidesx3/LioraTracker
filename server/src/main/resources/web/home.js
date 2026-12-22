// Shows a phone as soon as it has connected, or an agent as soon as it calls, without anyone reloading the page.
const { state: shown, look: at = '/state' } = document.body.dataset;

// Not under someone's hands: a form being filled in, or a line opened to read.
const inUse = () =>
  at === '/state' && (document.querySelector('details[open]') || document.activeElement?.matches('input'));

const look = async () => {
  if (document.hidden || inUse()) return;
  try {
    const answer = await fetch(at);
    // Signed out meanwhile, or something new to show.
    if (answer.status === 401 || (answer.ok && (await answer.text()) !== shown)) location.reload();
  } catch {
    // The server restarts, or the network is gone: the next look tells.
  }
};

setInterval(look, 3000);
document.addEventListener('visibilitychange', look);

const copy = async (text) => {
  try {
    await navigator.clipboard.writeText(text.textContent);
  } catch {
    // Over plain http there's no clipboard, but what's selected can still be copied.
    getSelection().selectAllChildren(text);
    document.execCommand('copy');
  }
};

for (const button of document.querySelectorAll('button.copy')) {
  const name = button.textContent;
  button.hidden = false;
  button.addEventListener('click', async () => {
    await copy(button.parentElement.querySelector('code'));
    button.textContent = button.dataset.done;
    setTimeout(() => (button.textContent = name), 2000);
  });
}
