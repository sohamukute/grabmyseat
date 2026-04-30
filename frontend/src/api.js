let auth = ''

export function login(username, password) {
  auth = 'Basic ' + btoa(username + ':' + password)
}

export function loggedIn() {
  return auth !== ''
}

// status 0 means the request never reached the server
export async function api(path, { method = 'GET', body, headers = {} } = {}) {
  const all = { ...headers, Authorization: auth }
  if (body) all['Content-Type'] = 'application/json'
  try {
    const res = await fetch('/api' + path, { method, headers: all, body: body && JSON.stringify(body) })
    const data = await res.json().catch(() => null)
    return { ok: res.ok, status: res.status, data }
  } catch {
    return { ok: false, status: 0, data: null }
  }
}
