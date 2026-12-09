function exercisePhotoLookup() {
  return `<details id="exercise-photo" class="exercise-photo" ${location.hash === '#exercise-photo' ? 'open' : ''}>
    <summary>拍照查器械和动作</summary>
    <p id="exercise-photo-help" class="journal-note">拍清楚一台器械或铭牌。查动作时，尽量拍到完整姿势。</p>
    <div class="form-actions">
      <button type="button" class="secondary-button" data-photo-picker="exercise-camera" aria-describedby="exercise-photo-help">拍照</button>
      <button type="button" class="secondary-button" data-photo-picker="exercise-gallery" aria-describedby="exercise-photo-help">选照片</button>
    </div>
    <input id="exercise-camera" type="file" accept="image/*" capture="environment" hidden>
    <input id="exercise-gallery" type="file" accept="image/*" hidden>
    <div id="exercise-photo-review" hidden>
      <img id="exercise-photo-preview" alt="待识别的照片">
      <p class="journal-note">点「开始识别」后，照片会发送给配置的识别服务。</p>
      <div class="form-actions">
        <button id="identify-exercise" type="button">开始识别</button>
        <button id="remove-exercise-photo" type="button" class="secondary-button">移除照片</button>
      </div>
    </div>
    <p id="exercise-photo-status" class="form-status" role="status"></p>
    <div id="exercise-photo-results"></div>
  </details>`;
}

function bindExercisePhotoLookup(rows) {
  const panel = document.querySelector('#exercise-photo');
  const camera = panel.querySelector('#exercise-camera');
  const review = panel.querySelector('#exercise-photo-review');
  const preview = panel.querySelector('#exercise-photo-preview');
  const submit = panel.querySelector('#identify-exercise');
  const remove = panel.querySelector('#remove-exercise-photo');
  const status = panel.querySelector('#exercise-photo-status');
  const results = panel.querySelector('#exercise-photo-results');
  const byId = new Map(rows.map(row => [row.id, row]));
  const pickers = [...panel.querySelectorAll('[data-photo-picker]')];
  let image;
  let previewUrl;

  function clearPhoto() {
    if (previewUrl) URL.revokeObjectURL(previewUrl);
    previewUrl = undefined;
    image = undefined;
    preview.removeAttribute('src');
    review.hidden = true;
    results.textContent = '';
    status.textContent = '';
    submit.textContent = '开始识别';
  }

  function setBusy(busy) {
    for (const button of [...pickers, submit, remove]) button.disabled = busy;
  }

  for (const button of pickers) {
    const input = panel.querySelector('#' + button.dataset.photoPicker);
    button.onclick = () => input.click();
    input.onchange = async () => {
      const file = input.files[0];
      input.value = '';
      if (!file) return;
      clearPhoto();
      setBusy(true);
      status.textContent = '正在读取照片…';
      try {
        image = await prepareExercisePhoto(file);
        previewUrl = URL.createObjectURL(image);
        preview.src = previewUrl;
        review.hidden = false;
        status.textContent = '';
      } catch {
        status.textContent = '无法读取这张照片，请重新拍照或选择 JPG、PNG 图片。';
      } finally {
        setBusy(false);
      }
    };
  }

  remove.onclick = () => {
    clearPhoto();
    panel.querySelector('[data-photo-picker="' + camera.id + '"]').focus();
  };
  submit.onclick = async () => {
    if (!image || submit.disabled) return;
    setBusy(true);
    results.textContent = '';
    status.textContent = '正在识别照片…';
    try {
      const response = await fetch('/api/library/photo', {
        method: 'POST',
        headers: {'Content-Type': 'image/jpeg'},
        body: image
      });
      if (response.status === 401) {
        location.replace(loginPage());
        return;
      }
      if (!response.ok) {
        const messages = {
          400: '无法读取照片，请重新选择。',
          413: '照片太大，请换一张。',
          503: '拍照识别暂不可用，可先按名称搜索。',
          504: '识别超时，请重试。'
        };
        throw new Error(messages[response.status] || '识别服务暂不可用，请稍后重试。');
      }
      const match = await response.json();
      const matches = match.exerciseIds.map(id => byId.get(id)).filter(Boolean);
      if (!matches.length) {
        status.textContent = '动作库里没有找到明确匹配。可以靠近铭牌重拍，或按名称搜索。';
        return;
      }
      const title = match.kind === 'equipment' ? '可能的器械：' + match.equipment : '可能的动作';
      status.textContent = `${title}，找到 ${matches.length} 个动作。`;
      results.innerHTML = matches.map(exerciseCard).join('');
    } catch (error) {
      status.textContent = error instanceof TypeError ? '网络连接失败，请重试。' : error.message;
    } finally {
      setBusy(false);
      submit.textContent = '重新识别';
    }
  };
}

async function prepareExercisePhoto(file) {
  const source = URL.createObjectURL(file);
  try {
    const photo = new Image();
    photo.src = source;
    await photo.decode();
    const scale = Math.min(1, 1600 / Math.max(photo.naturalWidth, photo.naturalHeight));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(photo.naturalWidth * scale));
    canvas.height = Math.max(1, Math.round(photo.naturalHeight * scale));
    const context = canvas.getContext('2d', {alpha: false});
    context.fillStyle = '#fff';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.drawImage(photo, 0, 0, canvas.width, canvas.height);
    const jpeg = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.85));
    if (!jpeg || jpeg.size > 2 * 1024 * 1024) throw new Error('Invalid photo');
    return jpeg;
  } finally {
    URL.revokeObjectURL(source);
  }
}
