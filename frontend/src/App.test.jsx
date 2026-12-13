import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from './App.jsx';

const draft = {appName:'Reading tracker',purpose:'Track books I have read',users:['Readers'],entities:[{name:'Book',fields:[{name:'title',type:'string'}]}],features:['Add a book'],screens:['Library'],authentication:'None',constraints:['Local only'],assumptions:['Single user'],openQuestions:['Should it support ratings?']};
const payload = (messages=['What should the library track?'], overrides={}) => ({session:{id:'session-1',status:'DRAFT',version:1,draft,...overrides},messages:messages.map((content,i)=>({id:String(i),role:i%2?'user':'assistant',content}))});
const readyPayload=(status='DRAFT')=>payload(['Everything captured.'],{status,draft:{...draft,openQuestions:[]}});
const runPayload={run:{id:'run-123',session_id:'session-1',version:1,status:'QUEUED'},stages:[],repairs:[],qualityDecisions:[],qualityChecks:[],qualityReport:{}};
const response = (body, ok=true) => ({ok,json:async()=>body});

beforeEach(()=>{localStorage.clear();global.fetch=vi.fn();});
afterEach(()=>cleanup());

describe('requirements gathering and review',()=>{
  it('starts a conversation and keeps transcript distinct from the editable draft',async()=>{
    const user=userEvent.setup();global.fetch.mockResolvedValueOnce(response(payload(['What should the library track?'])));
    render(<App/>);
    expect(screen.getByRole('textbox',{name:'Your app idea'})).toBeInTheDocument();
    await user.type(screen.getByRole('textbox',{name:'Your app idea'}),'A reading tracker');
    await user.click(screen.getByRole('button',{name:/start conversation/i}));
    expect(await screen.findByText('What should the library track?')).toBeInTheDocument();
    expect(screen.getByRole('log',{name:'Conversation transcript'})).toBeInTheDocument();
    expect(screen.getByRole('textbox',{name:'Purpose (required)'})).toHaveValue('Track books I have read');
    expect(screen.getByRole('textbox',{name:'Assumptions'})).toHaveValue('Single user');
    expect(screen.getByRole('textbox',{name:'Open questions'})).toHaveValue('Should it support ratings?');
    expect(localStorage.getItem('factory-session')).toBe('session-1');
  });

  it('sends a reply by keyboard, updates the transcript, and preserves input on request failure',async()=>{
    localStorage.setItem('factory-session','session-1');
    global.fetch.mockResolvedValueOnce(response(payload(['What should the library track?']))).mockResolvedValueOnce(response({message:'Service unavailable'},false));
    const user=userEvent.setup();render(<App/>);
    const input=await screen.findByRole('textbox',{name:'Your reply'});
    await user.type(input,'Include read dates');await user.keyboard('{Enter}');
    expect(await screen.findByRole('alert')).toHaveTextContent('Service unavailable');
    expect(input).toHaveValue('Include read dates');
    expect(screen.getByText('What should the library track?')).toBeInTheDocument();
  });

  it('saves edited draft fields and reflects the returned revision',async()=>{
    localStorage.setItem('factory-session','session-1');
    global.fetch.mockResolvedValueOnce(response(payload())).mockResolvedValueOnce(response({...payload(),session:{...payload().session,draft:{...draft,purpose:'Track reading goals and finished books'}}}));
    const user=userEvent.setup();render(<App/>);
    const purpose=await screen.findByRole('textbox',{name:'Purpose (required)'});
    await user.clear(purpose);await user.type(purpose,'Track reading goals and finished books');
    await user.click(screen.getByRole('button',{name:'Save draft'}));
    await waitFor(()=>expect(screen.getByRole('button',{name:'Save draft'})).toBeDisabled());
    expect(global.fetch.mock.calls[1][1].method).toBe('PUT');
    expect(JSON.parse(global.fetch.mock.calls[1][1].body).draft.purpose).toBe('Track reading goals and finished books');
    expect(screen.getAllByRole('status').some(node=>node.textContent==='Draft')).toBe(true);
    expect(purpose).toHaveValue('Track reading goals and finished books');
  });

  it('shows an empty transcript and a loading state while resuming',async()=>{
    localStorage.setItem('factory-session','session-1');
    let resolve;global.fetch.mockReturnValueOnce(new Promise(r=>{resolve=r;}));
    render(<App/>);
    expect(screen.getByRole('status')).toHaveTextContent('Resuming your saved conversation');
    resolve(response(payload([])));
    expect(await screen.findByText('No messages yet. Send a reply to continue.')).toBeInTheDocument();
  });

  it('resumes saved transcript and draft after a reload',async()=>{
    localStorage.setItem('factory-session','session-1');global.fetch.mockResolvedValueOnce(response(payload(['Earlier question','Earlier answer'])));
    render(<App/>);
    expect(await screen.findByText('Earlier question')).toBeInTheDocument();
    expect(screen.getByText('Earlier answer')).toBeInTheDocument();
    expect(screen.getByRole('textbox',{name:'Purpose (required)'})).toHaveValue('Track books I have read');
  });

  it('keeps the initial prompt when starting fails',async()=>{
    global.fetch.mockResolvedValueOnce(response({message:'Gatherer unavailable'},false));
    const user=userEvent.setup();render(<App/>);
    const idea=screen.getByRole('textbox',{name:'Your app idea'});
    await user.type(idea,'A personal reading tracker');await user.click(screen.getByRole('button',{name:/start conversation/i}));
    expect(await screen.findByRole('alert')).toHaveTextContent('Gatherer unavailable');
    expect(idea).toHaveValue('A personal reading tracker');
  });

describe('final review and generation submission',()=>{
  it('does not submit a run from a chat turn and explains blocking review items',async()=>{
    localStorage.setItem('factory-session','session-1');global.fetch.mockResolvedValueOnce(response(payload()));
    const user=userEvent.setup();render(<App/>);
    expect(await screen.findByRole('region',{name:'Final requirements snapshot'})).toHaveTextContent('Snapshot version 1');
    expect(screen.getByRole('button',{name:'Confirm requirements and start generation'})).toBeDisabled();
    expect(screen.getByRole('list',{name:'Items to resolve before generation'})).toHaveTextContent('Resolve all open questions');
    expect(global.fetch).toHaveBeenCalledTimes(1);
    expect(global.fetch.mock.calls[0][0]).toContain('/api/requirements/session-1');
    expect(global.fetch.mock.calls.some(([url])=>String(url).includes('/api/runs'))).toBe(false);
  });

  it('confirms explicitly, prevents a double submit, and links to the created run',async()=>{
    localStorage.setItem('factory-session','session-1');
    let resolveConfirm;global.fetch.mockResolvedValueOnce(response(readyPayload())).mockReturnValueOnce(new Promise(resolve=>{resolveConfirm=resolve;})).mockResolvedValueOnce(response(runPayload)).mockResolvedValueOnce(response(readyPayload('CONFIRMED')));
    const user=userEvent.setup();render(<App/>);
    const button=await screen.findByRole('button',{name:'Confirm requirements and start generation'});
    expect(screen.getByRole('region',{name:'Final requirements snapshot'})).toHaveTextContent('Add a book');
    await user.dblClick(button);
    expect(global.fetch.mock.calls.filter(([url])=>String(url).includes('/confirm'))).toHaveLength(1);
    expect(JSON.parse(global.fetch.mock.calls[1][1].body)).toEqual({version:1});
    resolveConfirm(response({snapshot:{version:1}}));
    expect(await screen.findByRole('region',{name:'Generation run'})).toHaveTextContent('run-123');
    expect(screen.getByRole('link',{name:'View generation run →'})).toHaveAttribute('href','#generation-run');
    expect(localStorage.getItem('factory-run')).toBe('run-123');
    expect(global.fetch.mock.calls.filter(([url,options])=>String(url).includes('/api/runs')&&options?.method==='POST')).toHaveLength(1);
  });

  it('lets the user retry run creation after confirmation succeeds but submission fails',async()=>{
    localStorage.setItem('factory-session','session-1');
    global.fetch.mockResolvedValueOnce(response(readyPayload())).mockResolvedValueOnce(response({snapshot:{version:1}})).mockResolvedValueOnce(response({message:'Run service unavailable'},false)).mockResolvedValueOnce(response(readyPayload('CONFIRMED'))).mockResolvedValueOnce(response(runPayload)).mockResolvedValueOnce(response(readyPayload('CONFIRMED')));
    const user=userEvent.setup();render(<App/>);
    await user.click(await screen.findByRole('button',{name:'Confirm requirements and start generation'}));
    expect(await screen.findByRole('alert')).toHaveTextContent('Run service unavailable');
    await user.click(await screen.findByRole('button',{name:'Retry generation run submission'}));
    expect(await screen.findByRole('region',{name:'Generation run'})).toHaveTextContent('run-123');
    expect(global.fetch.mock.calls.filter(([url,options])=>String(url).includes('/api/runs')&&options?.method==='POST')).toHaveLength(2);
  });
});

});
