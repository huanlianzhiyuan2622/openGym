function setupBeginnerGuide(user, searchUrl, showPrompt = true) {
  const prompt = document.querySelector('#training-experience-prompt');
  if (!prompt) return;
  const tip = document.querySelector('#beginner-equipment-tip');
  const settings = document.querySelector('#training-experience-settings');
  const choice = settings?.querySelector('select');
  const controls = [...prompt.querySelectorAll('button'), ...(settings?.querySelectorAll('button, select') ?? [])];
  const dismissalKey = `opengym:equipment-tip-dismissed:${user.id}`;
  let dismissed = false;
  try {
    dismissed = sessionStorage.getItem(dismissalKey) === 'true';
  } catch {
    // Keep dismissal available on the current page if storage is blocked.
  }

  function render() {
    prompt.hidden = !showPrompt || user.trainingExperience != null;
    if (tip) tip.hidden = user.trainingExperience !== 'beginner' || dismissed;
    if (choice) choice.value = user.trainingExperience ?? '';
  }

  function bindSave(form, getChoice) {
    const status = form.querySelector('[role="status"]');
    form.addEventListener('submit', async event => {
      event.preventDefault();
      const trainingExperience = getChoice(event);
      if (!trainingExperience || controls.some(control => control.disabled)) return;
      controls.forEach(control => control.disabled = true);
      status.textContent = '正在保存…';
      try {
        await authRequest('training-experience', {trainingExperience});
        user.trainingExperience = trainingExperience;
        render();
        status.textContent = '训练经验已保存。';
        if (prompt.contains(form)) {
          const next = tip && !tip.hidden ? tip.querySelector('h2') : document.querySelector('#view h1');
          if (next) {
            next.tabIndex = -1;
            next.focus({preventScroll: true});
          }
        }
      } catch (error) {
        if (error.status === 401) location.assign(loginPage());
        else status.textContent = '保存失败，请重试。';
      } finally {
        controls.forEach(control => control.disabled = false);
      }
    });
  }

  bindSave(prompt.querySelector('form'), event => event.submitter?.value);
  if (settings) bindSave(settings, () => choice.value);
  if (tip) {
    tip.querySelector('a').href = searchUrl;
    tip.querySelector('button').addEventListener('click', () => {
      dismissed = true;
      try {
        sessionStorage.setItem(dismissalKey, 'true');
      } catch {
        // Dismissal still applies on this page.
      }
      render();
      const heading = document.querySelector('#view h1');
      heading.tabIndex = -1;
      heading.focus({preventScroll: true});
    });
  }

  render();
}
