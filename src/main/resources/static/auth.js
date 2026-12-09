function loginPage() {
  return '/login.html?' + new URLSearchParams({next: location.pathname + location.search});
}

async function authRequest(path, body) {
  const options = {headers: {Accept: 'application/json'}};
  if (body !== undefined) {
    options.method = 'POST';
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(body);
  }
  const response = await fetch('/api/auth/' + path, options);
  if (response.status === 204) return;
  const result = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = new Error(result.message || '操作失败，请稍后重试。');
    error.status = response.status;
    throw error;
  }
  return result;
}

function bindAccountPanel(user) {
  const find = id => document.getElementById(id);
  const form = find('initialPassword');
  const status = find('accountStatus');
  find('accountPhone').textContent = user.phone;
  form.hidden = user.hasPassword;
  form.onsubmit = async event => {
    event.preventDefault();
    event.submitter.disabled = true;
    status.textContent = '正在保存密码…';
    try {
      await authRequest('password', {password: find('newPassword').value});
      form.reset();
      form.hidden = true;
      status.textContent = '密码已保存。下次可以使用手机号与密码登录。';
    } catch (error) {
      if (error.status === 401) location.assign(loginPage());
      else status.textContent = error.message;
    } finally {
      event.submitter.disabled = false;
    }
  };
  find('logout').onclick = async event => {
    const button = event.currentTarget;
    button.disabled = true;
    status.textContent = '正在退出登录…';
    try {
      await authRequest('logout', {});
      location.replace('/login.html');
    } catch (error) {
      if (error.status === 401) location.replace('/login.html');
      else status.textContent = error.message;
    } finally {
      button.disabled = false;
    }
  };
}

function initializeLogin(form) {
  const find = id => document.getElementById(id);
  const mode = find('loginMode');
  const phone = find('phone');
  const code = find('code');
  const password = find('password');
  const send = find('sendCode');
  const signIn = find('signIn');
  const status = find('loginStatus');
  let busy = false;
  let retryAt = 0;

  function updateButtons() {
    const seconds = Math.max(0, Math.ceil((retryAt - Date.now()) / 1000));
    send.disabled = busy || seconds > 0;
    send.textContent = seconds ? `${seconds} 秒后重试` : '获取验证码';
    signIn.disabled = busy;
    mode.disabled = busy;
    phone.readOnly = busy;
  }

  mode.onchange = () => {
    const useSms = mode.value === 'sms';
    find('codeLabel').hidden = code.disabled = send.hidden = !useSms;
    find('passwordLabel').hidden = password.disabled = useSms;
    find('loginHint').hidden = !useSms;
    status.textContent = '';
  };
  mode.onchange();

  send.onclick = async () => {
    if (!phone.reportValidity()) return;
    busy = true;
    updateButtons();
    status.textContent = '正在发送验证码…';
    try {
      const result = await authRequest('sms/send', {phone: phone.value});
      retryAt = Date.now() + result.retryAfterSeconds * 1000;
      const timer = setInterval(() => {
        updateButtons();
        if (Date.now() >= retryAt) clearInterval(timer);
      }, 1000);
      status.textContent = '验证码已发送，五分钟内有效。';
      code.focus();
    } catch (error) {
      status.textContent = error.message;
    } finally {
      busy = false;
      updateButtons();
    }
  };

  form.onsubmit = async event => {
    event.preventDefault();
    if (busy) return;
    busy = true;
    updateButtons();
    status.textContent = '正在登录…';
    try {
      const credentials = mode.value === 'sms' ? {code: code.value} : {password: password.value};
      await authRequest('login/' + mode.value, {phone: phone.value, ...credentials});
      const next = new URLSearchParams(location.search).get('next') || '/';
      location.replace(/^\/(?:history|library|food|training)?(?:\?|$)/.test(next) ? next : '/');
    } catch (error) {
      status.textContent = error.message;
    } finally {
      busy = false;
      updateButtons();
    }
  };
}

const loginForm = document.getElementById('loginForm');
if (loginForm) initializeLogin(loginForm);
