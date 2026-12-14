import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import App from './App.jsx';

const draft = {appName:'Reading tracker',purpose:'Track books I have read',users:['Readers'],entities:[{name:'Book',fields:[{name:'title',type:'string'}]}],features:['Add a book'],screens:['Library'],authentication:'None',constraints:['Local only'],assumptions:['Single user'],openQuestions:['Should it support ratings?']};
const payload = (messages=['What should the library track?'], overrides={}) => ({session:{id:'session-1',status:'DRAFT',version:1,draft,...overrides},messages:messages.map((content,i)=>({id:String(i),role:i%2?'user':'assistant',content}))});
const readyPayload=(status='DRAFT')=>payload(['Everything captured.'],{status,draft:{...draft,openQuestions:[]}});
const runPayload={run:{id:'run-123',session_id:'session-1',version:1,status:'QUEUED'},stages:[],repairs:[],qualityDecisions:[],qualityChecks:[],qualityReport:{}};
const runDetails=(status='RUNNING',current_stage='BACKEND',checks=[],qualityReport={})=>({...runPayload,artifact:{available:true,fileCount:8,downloadUrl:'/api/runs/run-123/project.zip',status},preflightReport:{decision:'READY',summary:'Pre-flight passed.',blockers:[],findings:[]},run:{...runPayload.run,status,current_stage,error_summary:status==='FAILED'?'Frontend compilation failed because a required module is missing.':null,updated_at:'2026-12-13T10:00:00Z'},stages:[{stage:'PREFLIGHT',attempt:1,status:'COMPLETED'},{stage:'PLAN',attempt:1,status:'COMPLETED'},{stage:'TEST_AUTHORING',attempt:1,status:'COMPLETED'},{stage:'WORKSPACE_SETUP',attempt:1,status:'COMPLETED'},{stage:'BACKEND',attempt:1,status:current_stage==='BACKEND'?'RUNNING':'COMPLETED'},{stage:'FRONTEND',attempt:1,status:current_stage==='FRONTEND'?(status==='FAILED'?'FAILED':'RUNNING'):'PENDING'},{stage:'QUALITY',attempt:1,status:'PENDING'}],qualityChecks:checks,qualityReport});
const response = (body, ok=true) => ({ok,json:async()=>body});

beforeEach(()=>{localStorage.clear();global.fetch=vi.fn();});
afterEach(()=>{cleanup();vi.useRealTimers();});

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

  it('requires unsaved draft edits to be saved before sending a chat reply',async()=>{
    localStorage.setItem('factory-session','session-1');
    global.fetch.mockResolvedValueOnce(response(payload()))
      .mockResolvedValueOnce(response(payload(['What should the library track?'],{version:2,draft:{...draft,appName:'Water tracker'}})))
      .mockResolvedValueOnce(response(payload(['What should the library track?','Include daily totals'],{version:3,draft:{...draft,appName:'Water tracker'}})));
    const user=userEvent.setup();render(<App/>);
    const appName=await screen.findByRole('textbox',{name:'App name'});
    await user.clear(appName);await user.type(appName,'Water tracker');
    const reply=screen.getByRole('textbox',{name:'Your reply'});
    await user.type(reply,'Include daily totals');
    expect(screen.getByRole('button',{name:'Send'})).toBeDisabled();
    expect(screen.getByText('Save your draft edits before sending a reply.')).toBeInTheDocument();
    expect(global.fetch).toHaveBeenCalledTimes(1);

    await user.click(screen.getByRole('button',{name:'Save draft'}));
    await screen.findByText('Draft saved.');
    expect(screen.getByRole('button',{name:'Send'})).toBeEnabled();
    await user.click(screen.getByRole('button',{name:'Send'}));
    expect(await screen.findByText('Include daily totals')).toBeInTheDocument();
    expect(screen.getByRole('textbox',{name:'App name'})).toHaveValue('Water tracker');
  });

  it('locks the draft and reply fields while a save is in flight',async()=>{
    localStorage.setItem('factory-session','session-1');
    let finishSave;
    global.fetch.mockResolvedValueOnce(response(payload())).mockReturnValueOnce(new Promise(resolve=>{finishSave=resolve;}));
    const user=userEvent.setup();render(<App/>);
    const purpose=await screen.findByRole('textbox',{name:'Purpose (required)'});
    await user.clear(purpose);await user.type(purpose,'Track daily reading goals');
    await user.click(screen.getByRole('button',{name:'Save draft'}));
    expect(purpose).toBeDisabled();
    expect(screen.getByRole('textbox',{name:'Your reply'})).toBeDisabled();
    finishSave(response(payload(['What should the library track?'],{version:2,draft:{...draft,purpose:'Track daily reading goals'}})));
    await screen.findByText('Draft saved.');
    expect(screen.getByRole('textbox',{name:'Purpose (required)'})).toHaveValue('Track daily reading goals');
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

  it('locks the initial prompt while the gatherer is responding',async()=>{
    let finishStart;global.fetch.mockReturnValueOnce(new Promise(resolve=>{finishStart=resolve;}));
    const user=userEvent.setup();render(<App/>);
    const idea=screen.getByRole('textbox',{name:'Your app idea'});
    await user.type(idea,'A personal reading tracker');
    await user.click(screen.getByRole('button',{name:/start conversation/i}));
    expect(idea).toBeDisabled();
    finishStart(response(payload()));
    expect(await screen.findByText('What should the library track?')).toBeInTheDocument();
  });

  it('clears a stale run pointer when starting a fresh conversation',async()=>{
    localStorage.setItem('factory-run','old-run');
    global.fetch.mockImplementation((url,options={})=>{
      if(String(url).includes('/api/runs/'))return Promise.resolve(response({...runDetails('COMPLETED',null),run:{...runPayload.run,id:'old-run',status:'COMPLETED'}}));
      if(options.method==='POST')return Promise.resolve(response({...payload([]),session:{...payload([]).session,id:'session-new'}}));
      return Promise.resolve(response(payload([])));
    });
    const user=userEvent.setup();render(<App/>);
    await user.type(screen.getByRole('textbox',{name:'Your app idea'}),'A new app');
    await user.click(screen.getByRole('button',{name:/start conversation/i}));
    expect(await screen.findByText('No messages yet. Send a reply to continue.')).toBeInTheDocument();
    expect(localStorage.getItem('factory-session')).toBe('session-new');
    expect(localStorage.getItem('factory-run')).toBeNull();
    expect(screen.queryByRole('region',{name:'Generation run'})).not.toBeInTheDocument();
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

  it('clears the previous run when creating a requirements revision',async()=>{
    localStorage.setItem('factory-session','session-1');localStorage.setItem('factory-run','run-123');
    const revision={...readyPayload(),session:{...readyPayload().session,id:'session-2'}};
    global.fetch.mockImplementation((url,options={})=>{
      if(String(url).includes('/api/runs/'))return Promise.resolve(response(runDetails('COMPLETED',null)));
      if(String(url).endsWith('/revisions'))return Promise.resolve(response(revision));
      return Promise.resolve(response(readyPayload('CONFIRMED')));
    });
    const user=userEvent.setup();render(<App/>);
    expect(await screen.findByRole('region',{name:'Generation run'})).toHaveTextContent('run-123');
    await user.click(screen.getByRole('button',{name:'Create a revision'}));
    expect(await screen.findByText('Draft',{selector:'span.status'})).toBeInTheDocument();
    expect(screen.queryByRole('region',{name:'Generation run'})).not.toBeInTheDocument();
    expect(localStorage.getItem('factory-session')).toBe('session-2');
    expect(localStorage.getItem('factory-run')).toBeNull();
  });
});


describe('generation run progress and quality results',()=>{
  const setup=()=>{localStorage.setItem('factory-session','session-1');localStorage.setItem('factory-run','run-123');};
  const route=async(runResponse)=>{global.fetch.mockImplementation(url=>String(url).includes('/api/runs/')?Promise.resolve(runResponse):Promise.resolve(response(readyPayload('CONFIRMED'))));};

  it('renders ordered stage statuses and the active stage',async()=>{
    setup();await route(response(runDetails('RUNNING','BACKEND')));render(<App/>);
    expect(await screen.findByRole('region',{name:'Generation run'})).toHaveTextContent('Currently working on Build backend.');
    const stages=screen.getByRole('list',{name:'Generation stages'});
    expect([...stages.querySelectorAll('li b')].map(node=>node.textContent)).toEqual(['Pre-flight check','Plan','Author tests','Set up workspace','Build backend','Build frontend','Run quality checks']);
    expect(stages).toHaveTextContent('RUNNING');
    expect(screen.getByText('Quality results will appear when the quality stage runs.')).toBeInTheDocument();
  });

  it('polls active runs and stops polling after a terminal response',async()=>{
    setup();let runRequest=0;global.fetch.mockImplementation(url=>{if(String(url).includes('/api/runs/')){runRequest++;return Promise.resolve(response(runRequest===1?runDetails('RUNNING','BACKEND'):runDetails('COMPLETED',null,[{name:'backend',stage:'QUALITY',status:'PASS',summary:'Backend suite passed.'}],{status:'COMPLETED',summary:'All checks passed.',checks:[{name:'backend',status:'PASS',summary:'Backend suite passed.'}]})));}return Promise.resolve(response(readyPayload('CONFIRMED')));});render(<App/>);
    expect(await screen.findByText('Currently working on Build backend.')).toBeInTheDocument();
    await act(async()=>{await new Promise(resolve=>setTimeout(resolve,2100));});
    expect((await screen.findAllByText('Generation completed.')).length).toBe(2);
    expect(global.fetch.mock.calls.filter(([url])=>String(url).includes('/api/runs/'))).toHaveLength(2);
    await act(async()=>{await new Promise(resolve=>setTimeout(resolve,2200));});
    expect(global.fetch.mock.calls.filter(([url])=>String(url).includes('/api/runs/'))).toHaveLength(2);
  });

  it('shows terminal failure stage and distinct pass, fail, and not-run checks',async()=>{
    setup();const checks=[{name:'backend',stage:'QUALITY',status:'PASS',summary:'Backend suite passed.',log:'Tests: 10, failures: 0'},{name:'frontend',stage:'QUALITY',status:'FAIL',summary:'Frontend compilation failed.',log:'Cannot resolve module x'},{name:'integration',stage:'QUALITY',status:'NOT_RUN',summary:'Integration check did not run.'},{name:'generated-app-e2e',stage:'QUALITY',status:'PASS',summary:'Feature journeys passed.',evidenceUrl:'/api/runs/run-123/app-e2e-results.zip'}];const report={status:'FAILED',summary:'Two required quality checks remain unresolved.',checks,unresolvedFailures:[{check:'frontend',status:'FAIL',summary:'Frontend compilation failed.'},{check:'integration',status:'NOT_RUN',summary:'Integration check did not run.'}]};await route(response(runDetails('FAILED','FRONTEND',checks,report)));render(<App/>);
    expect(await screen.findByText('Failed at Build frontend')).toBeInTheDocument();
    expect(screen.getByText('Frontend compilation failed because a required module is missing.')).toBeInTheDocument();
    expect(screen.getByText('Two required quality checks remain unresolved.')).toBeInTheDocument();
    const quality=screen.getByRole('region',{name:'Quality report'});expect(quality.querySelector('.quality-status.pass')).toHaveTextContent('PASS');expect(quality.querySelector('.quality-status.fail')).toHaveTextContent('FAIL');expect(quality.querySelector('.quality-status.not_run')).toHaveTextContent('NOT_RUN');
    expect(screen.getByRole('region',{name:'Generated project handoff'}).textContent).toContain('Partial project files are available below.');
    expect(screen.getByRole('link',{name:'Download generated project (.zip)'})).toHaveAttribute('href','/api/runs/run-123/project.zip');
    await userEvent.setup().click(screen.getByText('Generated app browser tests',{selector:'b'}));
    expect(screen.getByRole('link',{name:'Download browser test evidence (.zip)'})).toHaveAttribute('href','/api/runs/run-123/app-e2e-results.zip');
    await userEvent.setup().click(screen.getByText('frontend',{selector:'b'}));
    expect(screen.getByText('Cannot resolve module x')).toBeInTheDocument();
  });

  it('explains a pre-flight rejection and hides generated-project handoff',async()=>{
    setup();
    const blocked={...runPayload,artifact:{available:false,fileCount:0,downloadUrl:'/api/runs/run-123/project.zip',status:'NOT_DELIVERABLE'},preflightReport:{decision:'NOT_DELIVERABLE',summary:'Sorry, this app is not deliverable with the current setup yet.',blockers:['Stripe payments are unsupported.','Native mobile applications are unsupported.'],findings:[{requirementId:'feature:Payments',requirement:'Stripe payments',status:'UNSUPPORTED',explanation:'Payment processing is not implemented.'}]},run:{...runPayload.run,status:'NOT_DELIVERABLE',current_stage:'PREFLIGHT',error_summary:'Pre-flight found unsupported requirements.'},stages:[{stage:'PREFLIGHT',attempt:1,status:'BLOCKED'}]};
    await route(response(blocked));render(<App/>);
    expect(await screen.findByText('Sorry, we can’t build this app with the current setup yet.')).toBeInTheDocument();
    expect(screen.getByRole('region',{name:'Pre-flight report'})).toHaveTextContent('Stripe payments are unsupported.');
    expect(screen.getByRole('list',{name:'Generation stages'})).toHaveTextContent('BLOCKED');
    expect(screen.queryByRole('region',{name:'Quality report'})).not.toBeInTheDocument();
    expect(screen.queryByRole('region',{name:'Generated project handoff'})).not.toBeInTheDocument();
    expect(screen.queryByRole('link',{name:'Download generated project (.zip)'})).not.toBeInTheDocument();
  });

  it('shows loading and recovers from run API errors with a manual refresh',async()=>{
    setup();let resolve;global.fetch.mockImplementation(url=>String(url).includes('/api/runs/')?new Promise(r=>{resolve=r;}):Promise.resolve(response(readyPayload('CONFIRMED'))));render(<App/>);
    expect(await screen.findByText('Loading run details…')).toBeInTheDocument();
    resolve(response({message:'Run service unavailable'},false));
    expect(await screen.findByRole('alert')).toHaveTextContent('Could not load run details: Run service unavailable');
    global.fetch.mockImplementation(url=>String(url).includes('/api/runs/')?Promise.resolve(response(runDetails('COMPLETED',null,[],{status:'COMPLETED',summary:'No quality report was produced.'}))):Promise.resolve(response(readyPayload('CONFIRMED'))));
    await userEvent.setup().click(screen.getByRole('button',{name:'Retry run details'}));
    expect((await screen.findAllByText('Generation completed.')).length).toBe(2);
  });

  it('offers completed project download and shows the README prerequisites and commands',async()=>{
    setup();await route(response(runDetails('COMPLETED',null,[{name:'backend',stage:'QUALITY',status:'PASS',summary:'All backend tests passed.'}],{status:'COMPLETED',summary:'All required checks passed.'})));render(<App/>);
    expect(await screen.findByRole('link',{name:'Download generated project (.zip)'})).toHaveAttribute('download');
    expect(screen.getByRole('region',{name:'Generated project handoff'}).textContent).toContain('Quality outcome: COMPLETED — All required checks passed.');
    await userEvent.setup().click(screen.getByText('Prerequisites and run instructions'));
    expect(screen.getByText(/Java 21, Apache Maven 3.9 or newer, and Node.js 20/)).toBeInTheDocument();
    expect(screen.getByText('mvn -f backend/pom.xml spring-boot:run')).toBeInTheDocument();
    expect(screen.getByText(/npm run dev/)).toBeInTheDocument();
  });

  it('explains when a terminal failed run has no project files',async()=>{
    setup();const failed={...runDetails('FAILED','PLAN'),artifact:{available:false,fileCount:0,downloadUrl:'/api/runs/run-123/project.zip',status:'FAILED'}};await route(response(failed));render(<App/>);
    expect(await screen.findByText('No generated project files are available to download for this run.')).toBeInTheDocument();
    expect(screen.queryByRole('link',{name:'Download generated project (.zip)'})).not.toBeInTheDocument();
  });


  it('does not imply quality passed when no final quality report exists',async()=>{
    setup();await route(response(runDetails('COMPLETED',null,[],{})));render(<App/>);
    expect(await screen.findByText('Quality outcome:')).toBeInTheDocument();
    expect(screen.getByRole('region',{name:'Generated project handoff'}).textContent).toContain('Quality outcome: NOT_REPORTED');
  });

});

});
