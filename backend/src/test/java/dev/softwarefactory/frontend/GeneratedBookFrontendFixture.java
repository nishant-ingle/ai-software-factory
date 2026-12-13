package dev.softwarefactory.frontend;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendApiContractWriter;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.testing.TestAuthoringManifest.Artifact;
import dev.softwarefactory.testing.TestAuthoringManifest.CriterionDisposition;
import dev.softwarefactory.testing.TestAuthoringManifest.Persisted;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

final class GeneratedBookFrontendFixture {
    static final String API_TEST_PATH = "frontend/src/books.api.test.jsx";
    static final String COMPONENT_TEST_PATH = "frontend/src/Library.test.jsx";
    static final String APP_PATH = "frontend/src/App.jsx";
    static final String CSS_PATH = "frontend/src/App.css";

    private GeneratedBookFrontendFixture() {}

    static ImplementationPlan plan() {
        List<String> requirement = List.of("entity:Book");
        List<String> criterion = List.of("AC-BOOK-CRUD");
        List<ImplementationPlan.ApiOperation> operations = List.of(
                new ImplementationPlan.ApiOperation("Book", "List books", "GET", "/api/books", "List books", requirement, criterion),
                new ImplementationPlan.ApiOperation("Book", "Get book", "GET", "/api/books/{id}", "Get a book", requirement, criterion),
                new ImplementationPlan.ApiOperation("Book", "Create book", "POST", "/api/books", "Create a book", requirement, criterion),
                new ImplementationPlan.ApiOperation("Book", "Update book", "PUT", "/api/books/{id}", "Update a book", requirement, criterion),
                new ImplementationPlan.ApiOperation("Book", "Delete book", "DELETE", "/api/books/{id}", "Delete a book", requirement, criterion));
        return new ImplementationPlan("1.0", "Book shelf", "Track a personal book collection", requirement,
                List.of(new ImplementationPlan.PlannedEntity("Book", "A saved book", List.of(
                        new ImplementationPlan.PlannedField("title", "string", requirement),
                        new ImplementationPlan.PlannedField("rating", "integer", requirement)), requirement)),
                operations, List.of(new ImplementationPlan.Page("Library", "Saved books and their details", requirement, criterion)),
                List.of(new ImplementationPlan.AcceptanceCriterion("AC-BOOK-CRUD",
                        "Readers can create, view, update, and remove books", requirement)), List.of(), List.of(), List.of(), List.of());
    }

    static String app() {
        return """
                import { APP_CONFIG } from './crudConfig.js';
                import { CrudWorkspace } from './CrudWorkspace.jsx';
                import './App.css';

                export default function App() {
                  return (
                    <main className="app-shell">
                      <header className="hero">
                        <div><p className="eyebrow">YOUR WORKSPACE</p><h1>{APP_CONFIG.appName}</h1>
                          <p className="intro">{APP_CONFIG.purpose}</p></div>
                      </header>
                      <nav className="page-navigation" aria-label="Application pages">
                        {APP_CONFIG.pages.map((page, index) => <a key={page.name} href={`#page-${index}`}>{page.name}</a>)}
                      </nav>
                      {APP_CONFIG.pages.map((page, index) => <section className="planned-page" id={`page-${index}`} key={page.name}>
                        <h2>{page.name}</h2><p>{page.description}</p>
                        {index === 0 && <CrudWorkspace />}
                      </section>)}
                    </main>
                  );
                }
                """;
    }

    static String css() {
        return """
                :root { font-family: Inter, ui-sans-serif, system-ui, sans-serif; color: #17211d; background: #f4f6f1; font-synthesis: none; }
                * { box-sizing: border-box; }
                body { margin: 0; min-width: 320px; }
                button, input { font: inherit; }
                button { cursor: pointer; }
                button:focus-visible, input:focus-visible { outline: 3px solid #6c91ff; outline-offset: 2px; }
                .app-shell { width: min(1120px, calc(100% - 40px)); margin: 0 auto; padding: 54px 0 80px; }
                .hero { display: flex; justify-content: space-between; align-items: center; margin-bottom: 36px; }
                h1, h2, h3, p { margin-top: 0; }
                h1 { margin-bottom: 8px; font-size: clamp(2.4rem, 5vw, 4rem); letter-spacing: -.055em; }
                .intro { color: #5d6a64; font-size: 1.05rem; }
                .eyebrow { margin-bottom: 9px; color: #39765c; font-size: .72rem; font-weight: 800; letter-spacing: .14em; }
                .book-count { display: grid; width: 58px; height: 58px; place-items: center; border-radius: 50%; background: #dcebe1; color: #245c43; font-weight: 800; }
                .library-layout { display: grid; grid-template-columns: minmax(240px, 330px) 1fr; gap: 24px; align-items: start; }
                .book-form, .book-list { padding: 26px; border: 1px solid #e1e7e1; border-radius: 20px; background: #fff; box-shadow: 0 12px 40px #1937290a; }
                .book-form h2, .section-heading h2 { margin-bottom: 22px; font-size: 1.35rem; }
                .book-form label { display: block; margin: 17px 0 7px; font-size: .9rem; font-weight: 700; }
                .book-form input { width: 100%; padding: 11px 12px; border: 1px solid #ccd7ce; border-radius: 9px; background: #fbfcfa; }
                .field-error { margin: 6px 0 0; color: #a52a35; font-size: .82rem; }
                .primary-button, .quiet-button, .danger-button { min-height: 40px; padding: 8px 13px; border: 0; border-radius: 9px; font-weight: 700; }
                .primary-button { width: 100%; margin-top: 20px; background: #245f45; color: #fff; }
                .primary-button:disabled { opacity: .65; cursor: wait; }
                .quiet-button { background: #edf2ee; color: #344c3e; }
                .danger-button { background: #fff0ef; color: #a52a35; }
                .section-heading { display: flex; align-items: center; justify-content: space-between; }
                .status-card { padding: 20px; border-radius: 12px; background: #f4f7f4; color: #536159; }
                .empty-state { border: 1px dashed #c8d7cb; text-align: center; }
                .error-banner { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 16px; padding: 12px; border-radius: 10px; background: #fff1ef; color: #8e2630; }
                .books { display: grid; gap: 12px; margin: 0; padding: 0; list-style: none; }
                .book-card { display: flex; align-items: center; gap: 14px; padding: 14px; border: 1px solid #e7ece7; border-radius: 13px; }
                .book-mark { display: grid; flex: 0 0 42px; width: 42px; height: 52px; place-items: center; border-radius: 6px 10px 10px 6px; background: #e4efe7; color: #39765c; font-weight: 900; }
                .book-copy { flex: 1; min-width: 0; }
                .book-copy h3 { margin-bottom: 4px; overflow-wrap: anywhere; }
                .book-copy p { margin-bottom: 0; color: #66746b; font-size: .88rem; }
                .book-actions { display: flex; gap: 7px; }
                @media (max-width: 720px) {
                  .app-shell { width: min(100% - 28px, 540px); padding-top: 30px; }
                  .library-layout { grid-template-columns: 1fr; }
                  .book-form, .book-list { padding: 20px; }
                  .book-card { align-items: flex-start; flex-wrap: wrap; }
                  .book-copy { min-width: calc(100% - 65px); }
                  .book-actions { width: 100%; justify-content: flex-end; }
                }
                """;
    }

    static String apiTest() {
        return """
                import { afterEach, describe, expect, it, vi } from 'vitest';
                import { API_OPERATIONS, ApiError, apiRequest } from './api.js';

                afterEach(() => vi.unstubAllGlobals());

                describe('shared OpenAPI client', () => {
                  it('exposes only the exact CRUD methods and paths from the contract', () => {
                    expect(API_OPERATIONS).toEqual([
                      { method: 'GET', path: '/api/books' },
                      { method: 'POST', path: '/api/books' },
                      { method: 'DELETE', path: '/api/books/{id}' },
                      { method: 'GET', path: '/api/books/{id}' },
                      { method: 'PUT', path: '/api/books/{id}' },
                    ]);
                  });

                  it('encodes path parameters, sends JSON, and returns JSON', async () => {
                    const fetch = vi.fn().mockResolvedValue(new Response('{"id":7,"title":"Dune"}', {
                      status: 200, headers: { 'Content-Type': 'application/json' },
                    }));
                    vi.stubGlobal('fetch', fetch);
                    const book = await apiRequest('PUT', '/api/books/{id}', {
                      pathParams: { id: 'book 7' }, body: { title: 'Dune' },
                    });
                    expect(fetch).toHaveBeenCalledWith('/api/books/book%207', expect.objectContaining({
                      method: 'PUT', body: '{"title":"Dune"}',
                    }));
                    expect(book.title).toBe('Dune');
                  });

                  it('maps backend validation errors into ApiError field details', async () => {
                    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(
                      '{"message":"Validation failed","fieldErrors":{"title":"must not be blank"}}',
                      { status: 400, headers: { 'Content-Type': 'application/json' } },
                    )));
                    const error = await apiRequest('POST', '/api/books', { body: { title: '' } }).catch((failure) => failure);
                    expect(error).toBeInstanceOf(ApiError);
                    expect(error).toMatchObject({ status: 400, fieldErrors: { title: 'must not be blank' } });
                  });
                });
                """;
    }

    static String componentTest() {
        return """
                import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
                import { cleanup, render, screen, waitFor } from '@testing-library/react';
                import userEvent from '@testing-library/user-event';
                import { ApiError, apiRequest } from './api.js';
                import App from './App.jsx';

                vi.mock('./api.js', () => ({
                  ApiError: class ApiError extends Error { constructor(message, status, fieldErrors = {}) { super(message); this.status = status; this.fieldErrors = fieldErrors; } },
                  apiRequest: vi.fn(),
                }));

                beforeEach(() => { vi.clearAllMocks(); vi.spyOn(window, 'confirm').mockReturnValue(true); });
                afterEach(() => { cleanup(); vi.restoreAllMocks(); });

                describe('Library page', () => {
                  it('shows loading and empty states, then completes create, read, update, and confirmed delete', async () => {
                    let books = [];
                    let resolveInitialList;
                    let firstList = true;
                    apiRequest.mockImplementation((method, path, options = {}) => {
                      if (method === 'GET' && path === '/api/books') {
                        if (firstList) {
                          firstList = false;
                          return new Promise((resolve) => { resolveInitialList = () => resolve([...books]); });
                        }
                        return Promise.resolve([...books]);
                      }
                      if (method === 'POST' && path === '/api/books') {
                        const created = { id: 1, ...options.body }; books = [created]; return Promise.resolve(created);
                      }
                      if (method === 'GET' && path === '/api/books/{id}') return Promise.resolve(books.find((book) => book.id === options.pathParams.id));
                      if (method === 'PUT' && path === '/api/books/{id}') {
                        books = books.map((book) => book.id === options.pathParams.id ? { ...book, ...options.body } : book);
                        return Promise.resolve(books[0]);
                      }
                      if (method === 'DELETE' && path === '/api/books/{id}') { books = []; return Promise.resolve(undefined); }
                      throw new Error(`Unexpected operation ${method} ${path}`);
                    });
                    const user = userEvent.setup();
                    render(<App />);
                    expect(screen.getByRole('status')).toHaveTextContent(/loading books/i);
                    resolveInitialList();
                    await screen.findByText(/no books yet/i);

                    await user.type(screen.getByRole('textbox', { name: 'Title' }), 'Dune');
                    await user.type(screen.getByRole('spinbutton', { name: 'Rating' }), '5');
                    await user.click(screen.getByRole('button', { name: 'Add book' }));
                    expect(await screen.findByRole('heading', { name: 'Dune' })).toBeInTheDocument();
                    expect(apiRequest).toHaveBeenCalledWith('POST', '/api/books', { body: { title: 'Dune', rating: 5 } });

                    await user.click(screen.getByRole('button', { name: 'Edit Dune' }));
                    await waitFor(() => expect(apiRequest).toHaveBeenCalledWith('GET', '/api/books/{id}', { pathParams: { id: 1 } }));
                    const title = screen.getByRole('textbox', { name: 'Title' });
                    await user.clear(title);
                    await user.type(title, 'Dune Messiah');
                    await user.click(screen.getByRole('button', { name: 'Save changes' }));
                    expect(await screen.findByRole('heading', { name: 'Dune Messiah' })).toBeInTheDocument();
                    expect(apiRequest).toHaveBeenCalledWith('PUT', '/api/books/{id}', {
                      pathParams: { id: 1 }, body: { title: 'Dune Messiah', rating: 5 },
                    });

                    await user.click(screen.getByRole('button', { name: 'Delete Dune Messiah' }));
                    expect(window.confirm).toHaveBeenCalled();
                    await waitFor(() => expect(apiRequest).toHaveBeenCalledWith('DELETE', '/api/books/{id}', { pathParams: { id: 1 } }));
                    expect(await screen.findByText(/no books yet/i)).toBeInTheDocument();
                  });

                  it('shows inline and server validation errors, then recovers from a load error', async () => {
                    apiRequest.mockResolvedValueOnce([]).mockRejectedValueOnce(
                      new ApiError('Validation failed', 400, { title: 'A title is required by the server' }));
                    const user = userEvent.setup();
                    const page = render(<App />);
                    await screen.findByText(/no books yet/i);
                    await user.click(screen.getByRole('button', { name: 'Add book' }));
                    expect(screen.getByText('Title is required')).toBeInTheDocument();
                    expect(screen.getByRole('textbox', { name: 'Title' })).toHaveAttribute('aria-invalid', 'true');
                    await user.type(screen.getByRole('textbox', { name: 'Title' }), 'Dune');
                    await user.type(screen.getByRole('spinbutton', { name: 'Rating' }), '5');
                    await user.click(screen.getByRole('button', { name: 'Add book' }));
                    expect(await screen.findByText('A title is required by the server')).toBeInTheDocument();
                    expect(screen.getByRole('textbox', { name: 'Title' })).toHaveAttribute('aria-invalid', 'true');
                    page.unmount();

                    apiRequest.mockReset().mockRejectedValueOnce(new Error('Network offline')).mockResolvedValueOnce([]);
                    render(<App />);
                    expect(await screen.findByRole('alert')).toHaveTextContent('Network offline');
                    expect(screen.queryByText(/no books yet/i)).not.toBeInTheDocument();
                    await user.click(screen.getByRole('button', { name: 'Try again' }));
                    expect(await screen.findByText(/no books yet/i)).toBeInTheDocument();
                  });
                });
                """;
    }

    static Map<String, String> generatedFiles() {
        return Map.of(APP_PATH, app(), CSS_PATH, css());
    }

    static String manifestJson(ObjectMapper json) throws Exception {
        String api = apiTest();
        String component = componentTest();
        List<Artifact> tests = List.of(
                new Artifact(API_TEST_PATH, "FRONTEND_API", List.of("AC-BOOK-CRUD"), "RED", sha256(api)),
                new Artifact(COMPONENT_TEST_PATH, "FRONTEND_COMPONENT", List.of("AC-BOOK-CRUD"), "RED", sha256(component)));
        Persisted persisted = new Persisted("1.0", "1.0",
                List.of(new CriterionDisposition("AC-BOOK-CRUD", "AUTOMATED", "")), tests, 1, 0);
        return json.writerWithDefaultPrettyPrinter().writeValueAsString(persisted);
    }

    static String contractJson(ObjectMapper json) throws Exception {
        return json.writerWithDefaultPrettyPrinter().writeValueAsString(
                new BackendApiContractWriter(json).create(plan()));
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
