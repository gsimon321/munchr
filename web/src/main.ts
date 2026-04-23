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
    <button type="button" id="btn-save" disabled>Save answers</button>
  `
  root.append(card2)
  ;(card2.querySelector('#likes') as HTMLTextAreaElement).value = formState.likes
  ;(card2.querySelector('#dislikes') as HTMLTextAreaElement).value = formState.dislikes
  ;(card2.querySelector('#notes') as HTMLTextAreaElement).value = formState.notes

  const card3 = el('<div class="card"></div>')
  card3.innerHTML = `
    <h2 style="margin-top:0;font-size:1.1rem">3. Meal plan</h2>
    <div class="row">
      <button type="button" id="btn-plan" disabled>Generate weekly plan</button>
      <button type="button" class="secondary" id="btn-latest" disabled>Load latest plan</button>
    </div>
    <pre class="plan" id="plan-out" style="display:none"></pre>
  `
  root.append(card3)

  const devCard = el('<div class="card"></div>')
  devCard.innerHTML = `
    <h2 style="margin-top:0;font-size:1.1rem">Dev</h2>
    <p class="status">With <code>USE_FAKE_AI=true</code> and <code>ENABLE_DEV_BOOTSTRAP=true</code> on the API, seed demo cookbook chunks (no GCS).</p>
    <button type="button" class="secondary" id="btn-seed">Seed demo cookbook</button>
  `
  root.append(devCard)

  const lbl = card1.querySelector('#session-label')!
  if (sessionId) lbl.textContent = `Session: ${sessionId}`

  const btnSession = card1.querySelector('#btn-session') as HTMLButtonElement
  const btnSave = card2.querySelector('#btn-save') as HTMLButtonElement
  const btnPlan = card3.querySelector('#btn-plan') as HTMLButtonElement
  const btnLatest = card3.querySelector('#btn-latest') as HTMLButtonElement
  const planOut = card3.querySelector('#plan-out') as HTMLPreElement
  const btnSeed = devCard.querySelector('#btn-seed') as HTMLButtonElement

  if (displayedPlan) {
    planOut.textContent = JSON.stringify(JSON.parse(displayedPlan), null, 2)
    planOut.style.display = 'block'
  }

  btnSave.disabled = !sessionId
  btnPlan.disabled = !sessionId
  btnLatest.disabled = !sessionId

  btnSession.addEventListener('click', async () => {
    err = ''
    infoMsg = ''
    btnSession.disabled = true
    try {
      const s = await api<Session>('/sessions', { method: 'POST' })
      sessionId = s.id
      displayedPlan = null
      render()
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
      render()
    } finally {
      btnSession.disabled = false
    }
  })

  btnSave.addEventListener('click', async () => {
    if (!sessionId) return
    err = ''
    infoMsg = ''
    btnSave.disabled = true
    try {
      const likes = (card2.querySelector('#likes') as HTMLTextAreaElement).value.trim()
      const dislikes = (card2.querySelector('#dislikes') as HTMLTextAreaElement).value.trim()
      const notes = (card2.querySelector('#notes') as HTMLTextAreaElement).value.trim()
      await api(`/sessions/${sessionId}/answers`, {
        method: 'POST',
        body: JSON.stringify({
          answers: { likes, dislikes, notes },
        }),
      })
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      btnSave.disabled = false
      render()
    }
  })

  btnPlan.addEventListener('click', async () => {
    if (!sessionId) return
    err = ''
    infoMsg = ''
    btnPlan.disabled = true
    try {
      const jsonText = await api<string>(`/sessions/${sessionId}/plans`, {
        method: 'POST',
        parseJson: false,
      })
      displayedPlan = jsonText
      planOut.textContent = JSON.stringify(JSON.parse(jsonText), null, 2)
      planOut.style.display = 'block'
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
      render()
    } finally {
      btnPlan.disabled = false
    }
  })

  btnLatest.addEventListener('click', async () => {
    if (!sessionId) return
    err = ''
    infoMsg = ''
    btnLatest.disabled = true
    try {
      const jsonText = await api<string>(`/sessions/${sessionId}/plans/latest`, {
        parseJson: false,
      })
      displayedPlan = jsonText
      planOut.textContent = JSON.stringify(JSON.parse(jsonText), null, 2)
      planOut.style.display = 'block'
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
      render()
    } finally {
      btnLatest.disabled = false
    }
  })

  btnSeed.addEventListener('click', async () => {
    err = ''
    infoMsg = ''
    btnSeed.disabled = true
    try {
      await api<{ cookbookId: string }>('/dev/bootstrap-demo', { method: 'POST' })
      infoMsg = 'Demo cookbook seeded. You can generate a plan.'
    } catch (e) {
      err = e instanceof Error ? e.message : String(e)
    } finally {
      btnSeed.disabled = false
      render()
    }
  })
}

render()
