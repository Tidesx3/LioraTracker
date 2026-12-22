// Shows a phone as soon as it has connected, without anyone reloading the page.
const shown = document.body.dataset.state;

const look = async () => {
  if (document.hidden) return;
  try {
    const answer = await fetch('/state');
    // Signed out meanwhile, or something new to show.
    if (answer.status === 401 || (answer.ok && (await answer.text()) !== shown)) location.reload();
  } catch {
    // The server restarts, or the network is gone: the next look tells.
  }
};

setInterval(look, 3000);
document.addEventListener('visibilitychange', look);
