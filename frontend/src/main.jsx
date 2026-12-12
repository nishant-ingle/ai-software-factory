import React from 'react';
import { createRoot } from 'react-dom/client';
import './style.css';

const API = import.meta.env.VITE_API_URL || 'http://localhost:8080';
function App() {
  const [prompt,setPrompt]=React.useState(''); const [data,setData]=React.useState(null); const [error,setError]=React.useState(''); const [busy,setBusy]=React.useState(false);
  async function start(e){e.preventDefault();if(!prompt.trim())return;setBusy(true);setError('');try{const r=await fetch(`${API}/api/requirements`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({prompt})});if(!r.ok)throw new Error('Could not start a requirements session.');const d=await r.json();setData(d);localStorage.setItem('factory-session',d.session.id);setPrompt('');}catch(ex){setError(ex.message);}finally{setBusy(false);}}
  async function resume(id){setBusy(true);try{const r=await fetch(`${API}/api/requirements/${id}`);if(!r.ok)throw new Error();setData(await r.json());}catch{localStorage.removeItem('factory-session');}finally{setBusy(false);}}
  React.useEffect(()=>{const id=localStorage.getItem('factory-session');if(id)resume(id);},[]);
  return <main><header><div className="mark">F</div><div><h1>Software Factory</h1><p>Shape the idea before we build it.</p></div></header>
    {!data?<section className="welcome"><span className="eyebrow">START WITH AN IDEA</span><h2>What would you like to build?</h2><p>Describe it in your own words. We’ll clarify the details together before any code is generated.</p><form onSubmit={start}><label htmlFor="idea">Your app idea</label><textarea id="idea" value={prompt} onChange={e=>setPrompt(e.target.value)} placeholder="A simple app for tracking books I’ve read…" maxLength={8000}/><div className="form-foot"><small>{prompt.length}/8000</small><button disabled={busy||!prompt.trim()}>{busy?'Starting…':'Start conversation →'}</button></div></form>{error&&<p role="alert" className="error">{error}</p>}</section>
      :<section className="workspace"><div className="chat"><div className="chat-head"><div><span className="eyebrow">REQUIREMENTS CHAT</span><h2>Let’s clarify your idea</h2></div><span className="status">Draft</span></div><div className="messages">{data.messages.map(m=><article key={m.id} className={`message ${m.role}`}><b>{m.role==='user'?'You':'Requirement gatherer'}</b><p>{m.content}</p></article>)}</div><p className="hint">Conversation replies will be enabled in the next story.</p></div><aside><span className="eyebrow">LIVE SUMMARY</span><h3>Requirements draft</h3><p>Your structured requirements will take shape as we chat.</p></aside></section>}
  </main>
}
createRoot(document.getElementById('root')).render(<App/>);
