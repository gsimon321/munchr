import './style.css'

const API = '/api'

type Session = { id: string }

async function api<T>(
  path: string,
  init?: RequestInit & { parseJson?: boolean },
): Promise<T> {
  const res = await fetch(`${API}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers ?? {}),
    },
  })
  if (res.status === 204) {
    return undefined as T
  }
  const text = await res.text()
  if (!res.ok) {
    let msg = text || res.statusText
    try {
      const j = JSON.parse(text) as { error?: string }
      if (j.error) msg = j.error
    } catch {
      /* ignore */
    }
    throw new Error(msg)
  }
  if (!text) return undefined as T
  if (init?.parseJson === false) return text as T
  return JSON.parse(text) as T
}

function el(html: string): HTMLElement {
  const t = document.createElement('template')
  t.innerHTML = html.trim()
  return t.content.firstElementChild as HTMLElement
}

const root = document.querySelector<HTMLDivElement>('#app')!

let sessionId: string | null = null
let err = ''
let infoMsg = ''
let loading = false
let loadingMsg = ''
let displayedPlan: string | null = null
const formState = { likes: '', dislikes: '', notes: '' }

function snapshotFormFromDom() {
  const likes = document.querySelector('#likes') as HTMLTextAreaElement | null
  const dislikes = document.querySelector('#dislikes') as HTMLTextAreaElement | null
  const notes = document.querySelector('#notes') as HTMLTextAreaElement | null
  if (likes) formState.likes = likes.value
  if (dislikes) formState.dislikes = dislikes.value
  if (notes) formState.notes = notes.value
}

function render() {
  snapshotFormFromDom()
  root.innerHTML = ''
  root.append(
    el(`
      <h1>Munchr</h1>
      <p class="sub">Weekly dinner plan from your cookbooks (RAG + planner).</p>
    `),
  )

  if (loading) {
    const banner = el('<div class="loading-banner"></div>')
    banner.innerHTML = `<span class="spinner"></span><span>${loadingMsg}</span>`
    root.append(banner)
  }

  if (err) {
    const errBox = el('<div class="error"></div>')
    errBox.textContent = err
    root.append(errBox)
  }
  if (infoMsg) {
    const ok = el('<div class="info"></div>')
    ok.textContent = infoMsg
    root.append(ok)
  }

  const card1 = el('<div class="card"></div>')
  card1.innerHTML = `
    <h2 style="margin-top:0;font-size:1.1rem">1. Session</h2>
    <p class="status">Create a session, then answer a few prompts.</p>
    <div class="row">
      <button type="button" id="btn-session">New session</button>
      <span class="status" id="session-label">No session yet</span>
    </div>
  `
  root.append(card1)

  const card2 = el('<div class="card"></div>')
  card2.innerHTML = `
    <h2 style="margin-top:0;font-size:1.1rem">2. Preferences</h2>
    <label for="likes">Favourite foods / cuisines</label>
    <textarea id="likes" placeholder="e.g. Italian, tofu, roasted vegetables"></textarea>
    <label for="dislikes">Avoid</label>
    <textarea id="dislikes" placeholder="e.g. cilantro, very spicy"></textarea>
    <label for="notes">This week</label>
    <textarea id="notes" placeholder="e.g. busy Tue/Thu, want one soup night"></textarea>
    <button type="button" id="btn-save">Save answers</button>
  `
  root.append(card2)
  const likesEl   = card2.querySelector('#likes')    as HTMLTextAreaElement
  const dislikesEl = card2.querySelector('#dislikes') as HTMLTextAreaElement
  const notesEl   = card2.querySelector('#notes')    as HTMLTextAreaElement
  likesEl.value    = formState.likes
  dislikesEl.value = formState.dislikes
  notesEl.value    = formState.notes
  // Apply disabled state in JS — never via HTML attribute to avoid browser quirks.
  likesEl.disabled    = loading
  dislikesEl.disabled = loading
  notesEl.disabled    = loading

  const card3 = el('<div class="card"></div>')
  card3.innerHTML = `
    <h2 style="margin-top:0;font-size:1.1rem">3. Meal plan</h2>
    <div class="row">
      <button type="button" id="btn-plan">
        ${loading && loadingMsg.startsWith('Generating') ? '<span class="spinner-btn"></span> Generating…' : 'Generate weekly plan'}
      </button>
      <button type="button" class="secondary" id="btn-latest">Load latest plan</button>
    </div>
    <p class="hint" id="plan-hint" style="display:none">
      Running locally — this can take up to a minute while the model generates the plan.
    </p>
    <pre class="plan" id="plan-out" style="display:none"></pre>
  `
  root.append(card3)

  const devCard = el('<div class="card"></div>')
  devCard.innerHTML = `
    <h2 style="margin-top:0;font-size:1.1rem">Dev</h2>
    <p class="status">With <code>AI_BACKEND=ollama|fake</code> and <code>ENABLE_DEV_BOOTSTRAP=true</code>, seed demo cookbook chunks.</p>
    <button type="button" class="secondary" id="btn-seed">Seed demo cookbook</button>
  `
  root.append(devCard)

  const lbl = card1.querySelector('#session-label')!
  if (sessionId) lbl.textContent = `Session: ${sessionId}`

  const btnSession = card1.querySelector('#btn-session') as HTMLButtonElement
  const btnSave    = card2.querySelector('#btn-save')    as HTMLButtonElement
  const btnPlan    = card3.querySelector('#btn-plan')    as HTMLButtonElement
  const btnLatest  = card3.querySelector('#btn-latest')  as HTMLButtonElement
  const planOut    = card3.querySelector('#plan-out')    as HTMLPreElement
  const planHint   = card3.querySelector('#plan-hint')   as HTMLParagraphElement
  const btnSeed    = devCard.querySelector('#btn-seed')  as HTMLButtonElement

  if (displayedPlan) {
    planOut.textContent = JSON.stringify(JSON.parse(displayedPlan), null, 2)
    planOut.style.display = 'block'
  }

  // All disabled states are set here in JS — never via HTML template attributes.
  btnSession.disabled = loading
  btnSave.disabled    = !sessionId || loading
  btnPlan.disabled    = !sessionId || loading
  btnLatest.disabled  = !sessionId || loading
  btnSeed.disabled    = loading

  btnSession.addEventListener('click', async () => {
    err = ''
    infoMsg = ''
    loading = true
    loadingMsg = 'Creating session…'
    render()
    try {
      const s = await api<Session>('/sessions', { method: 'POST' })
      sessionId = s.id
      displayedPlan = null
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      loading = false
      loadingMsg = ''
      render()
    }
  })

  btnSave.addEventListener('click', async () => {
    if (!sessionId) return
    err = ''
    infoMsg = ''
    loading = true
    loadingMsg = 'Saving preferences…'
    render()
    try {
      const likes = formState.likes
      const dislikes = formState.dislikes
      const notes = formState.notes
      await api(`/sessions/${sessionId}/answers`, {
        method: 'POST',
        body: JSON.stringify({ answers: { likes, dislikes, notes } }),
      })
      infoMsg = 'Preferences saved. You can now generate a plan.'
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      loading = false
      loadingMsg = ''
      render()
    }
  })

  btnPlan.addEventListener('click', async () => {
    if (!sessionId) return
    err = ''
    infoMsg = ''
    loading = true
    loadingMsg = 'Generating plan — the local model may take up to a minute…'
    planHint.style.display = 'block'
    render()
    try {
      const jsonText = await api<string>(`/sessions/${sessionId}/plans`, {
        method: 'POST',
        parseJson: false,
      })
      displayedPlan = jsonText
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      loading = false
      loadingMsg = ''
      render()
    }
  })

  btnLatest.addEventListener('click', async () => {
    if (!sessionId) return
    err = ''
    infoMsg = ''
    loading = true
    loadingMsg = 'Loading plan…'
    render()
    try {
      const jsonText = await api<string>(`/sessions/${sessionId}/plans/latest`, {
        parseJson: false,
      })
      displayedPlan = jsonText
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      loading = false
      loadingMsg = ''
      render()
    }
  })

  btnSeed.addEventListener('click', async () => {
    err = ''
    infoMsg = ''
    loading = true
    loadingMsg = 'Seeding demo cookbook…'
    render()
    try {
      await api<{ cookbookId: string }>('/dev/bootstrap-demo', { method: 'POST' })
      infoMsg = 'Demo cookbook seeded. You can generate a plan.'
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      loading = false
      loadingMsg = ''
      render()
    }
  })
}

render()
