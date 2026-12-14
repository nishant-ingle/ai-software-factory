package dev.softwarefactory.frontend;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendNames;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import dev.softwarefactory.planning.ReadOnlyCollectionPlanClassifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Derives the repeatable CRUD interaction layer from the validated plan and shared API contract. */
@Component
public class FrontendCrudScaffoldWriter {
    private static final String CONFIG = "frontend/src/crudConfig.js";
    private static final String WORKSPACE = "frontend/src/CrudWorkspace.jsx";
    private static final String STYLES = "frontend/src/CrudWorkspace.css";
    private static final String FIGURE_WANDERER = "frontend/src/FigureWanderer.jsx";
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^}/]+)}");
    private final ObjectMapper json;

    public FrontendCrudScaffoldWriter(ObjectMapper json) {
        this.json = json;
    }

    public Map<String, String> create(ImplementationPlan plan, JsonNode apiContract) {
        if (plan == null || !"1.0".equals(plan.schemaVersion()) || plan.entities() == null || plan.entities().isEmpty()
                || plan.pages() == null || plan.pages().isEmpty() || apiContract == null
                || !apiContract.path("paths").isObject()) {
            throw new IllegalArgumentException("Frontend scaffold requires a valid plan, pages, entities, and API contract.");
        }
        boolean readOnlyCollection = ReadOnlyCollectionPlanClassifier.matches(plan);
        List<Map<String, Object>> entities = new ArrayList<>();
        for (PlannedEntity entity : plan.entities()) {
            if (entity == null || entity.fields() == null || entity.fields().isEmpty()) {
                throw new IllegalArgumentException("Each generated CRUD screen needs at least one planned entity field.");
            }
            Map<String, Map<String, Object>> operations = new LinkedHashMap<>();
            for (ApiOperation operation : plan.apiOperations()) {
                if (!entity.name().equalsIgnoreCase(operation.entity())) continue;
                String kind = operationKind(operation);
                if (kind == null) throw new IllegalArgumentException("Unsupported CRUD API operation: " + operation.method() + " " + operation.path());
                if (operations.putIfAbsent(kind, operationConfig(operation)) != null) {
                    throw new IllegalArgumentException("The plan repeats a " + kind + " operation for " + entity.name() + ".");
                }
                JsonNode contractOperation = apiContract.path("paths").path(operation.path()).path(operation.method().toLowerCase(Locale.ROOT));
                if (!contractOperation.isObject()) throw new IllegalArgumentException("A planned frontend operation is missing from the shared API contract.");
            }
            Set<String> requiredOperations = readOnlyCollection ? Set.of("list")
                    : Set.of("list", "get", "create", "update", "delete");
            if (!operations.keySet().equals(requiredOperations)) {
                throw new IllegalArgumentException(readOnlyCollection
                        ? "A read-only search or selector plan must include only one collection GET operation for " + entity.name() + "."
                        : "The shared plan must include list, get, create, update, and delete operations for " + entity.name() + ".");
            }
            List<Map<String, Object>> fields = entity.fields().stream().map(field -> Map.<String, Object>of(
                    "name", field.name(), "label", label(field.name()), "type", BackendNames.normalizeType(field.type()),
                    "required", !field.optional())).toList();
            entities.add(Map.of("name", entity.name(), "label", entity.name(), "plural", plural(entity.name()),
                    "fields", fields, "operations", operations));
        }
        boolean searchOnly = readOnlyCollection && plan.pages().size() == 1 && plan.entities().size() == 1
                && Pattern.compile("(?i)\\b(search|lookup|recommend)\\b")
                        .matcher(plan.pages().getFirst().name() + " " + plan.pages().getFirst().description()).find();
        String selectionDescription = plan.appName() + " " + plan.purpose() + " "
                + plan.pages().stream().map(page -> page.name() + " " + page.description())
                        .collect(java.util.stream.Collectors.joining(" ")) + " "
                + plan.acceptanceCriteria().stream().map(ImplementationPlan.AcceptanceCriterion::description)
                        .collect(java.util.stream.Collectors.joining(" "));
        boolean selectionOnly = readOnlyCollection && plan.pages().size() == 1 && plan.entities().size() == 1
                && Pattern.compile("(?i)\\b(select|selection|selector|choose|choice|pick)\\b").matcher(selectionDescription).find()
                && !Pattern.compile("(?i)\\b(add|create|edit|update|delete) (?:a |an |the )?(?:record|figure|item|entity)s?\\b")
                        .matcher(plan.pages().getFirst().name() + " " + plan.pages().getFirst().description()).find();
        boolean animatedSelection = selectionOnly && Pattern.compile("(?i)\\b(three\\.?js|3d|walk|walking|roam|roaming|wander|wandering|animation)\\b")
                .matcher(selectionDescription).find();
        Map<String, Object> config = Map.of("appName", plan.appName(), "purpose", plan.purpose(), "searchOnly", searchOnly,
                "selectionOnly", selectionOnly, "animatedSelection", animatedSelection,
                "pages", plan.pages().stream().map(page -> Map.of("name", page.name(), "description", page.description())).toList(),
                "entities", entities);
        try {
            String configSource = "export const APP_CONFIG = Object.freeze(" + json.writeValueAsString(config) + ");\n";
            Map<String, String> files = new LinkedHashMap<>();
            files.put(CONFIG, configSource);
            files.put(WORKSPACE, workspaceSource(animatedSelection));
            files.put(STYLES, stylesSource());
            if (animatedSelection) files.put(FIGURE_WANDERER, FigureWandererSource.source());
            return Map.copyOf(files);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Frontend CRUD configuration could not be serialized.", error);
        }
    }

    private String operationKind(ApiOperation operation) {
        String method = operation.method().toUpperCase(Locale.ROOT);
        boolean hasId = PATH_VARIABLE.matcher(operation.path()).find();
        if (method.equals("GET")) return hasId ? "get" : "list";
        if (method.equals("POST") && !hasId) return "create";
        if ((method.equals("PUT") || method.equals("PATCH")) && hasId) return "update";
        if (method.equals("DELETE") && hasId) return "delete";
        return null;
    }

    private Map<String, Object> operationConfig(ApiOperation operation) {
        Matcher matcher = PATH_VARIABLE.matcher(operation.path());
        String pathParameter = matcher.find() ? matcher.group(1) : "";
        return Map.of("method", operation.method().toUpperCase(Locale.ROOT), "path", operation.path(), "pathParameter", pathParameter);
    }

    private String label(String value) {
        String spaced = value.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ');
        return java.util.Arrays.stream(spaced.trim().split("\\s+"))
                .filter(part -> !part.isBlank())
                .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1))
                .collect(java.util.stream.Collectors.joining(" "));
    }

    private String plural(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.endsWith("s")) return value;
        if (lower.endsWith("y") && value.length() > 1) return value.substring(0, value.length() - 1) + "ies";
        return value + "s";
    }

    private String workspaceSource(boolean animatedSelection) {
        String source = """
                import { useEffect, useState } from 'react';
                import { ApiError, apiRequest } from './api.js';
                import { APP_CONFIG } from './crudConfig.js';
                /*FIGURE_WANDERER_IMPORT*/
                import './CrudWorkspace.css';

                function blankValues(entity) {
                  return Object.fromEntries(entity.fields.map((field) => [field.name, field.type === 'boolean' ? false : '']));
                }

                function displayName(entity, record) {
                  const primary = record[entity.fields[0]?.name];
                  return primary === undefined || primary === null || primary === ''
                    ? `${entity.label} ${record.id}` : String(primary);
                }

                function sentenceEntity(entity) {
                  return entity.label.charAt(0).toLowerCase() + entity.label.slice(1);
                }

                function inputType(type) {
                  if (type === 'integer' || type === 'long' || type === 'number') return 'number';
                  if (type === 'date') return 'date';
                  if (type === 'datetime') return 'datetime-local';
                  if (type === 'email') return 'email';
                  if (type === 'url') return 'url';
                  return 'text';
                }

                function validFieldValue(field, value) {
                  if (value === undefined || value === null || value === '' || (typeof value === 'string' && !value.trim())) return false;
                  if (field.type === 'integer' || field.type === 'long') return Number.isInteger(Number(value));
                  if (field.type === 'number') return Number.isFinite(Number(value));
                  return true;
                }

                function payloadValue(field, value) {
                  if (field.type === 'boolean') return Boolean(value);
                  if (field.type === 'integer' || field.type === 'long' || field.type === 'number') return Number(value);
                  return typeof value === 'string' ? value.trim() : value;
                }

                function rankRecords(entity, records, query) {
                  const terms = [...new Set(String(query).toLowerCase().split(/[^a-z0-9]+/).filter((term) => term.length > 1))];
                  if (!terms.length) return [];
                  const phrase = terms.join(' ');
                  return records.map((record) => {
                    const searchable = entity.fields.filter((field) => !/photo|image|url/i.test(field.name))
                      .map((field) => String(record[field.name] ?? '').toLowerCase());
                    let score = 0;
                    for (const term of terms) for (const value of searchable) {
                      if (value.split(/[^a-z0-9]+/).includes(term)) score += 2;
                      else if (value.includes(term)) score += 1;
                    }
                    if (searchable.some((value) => value.includes(phrase))) score += 2;
                    return { record, score };
                  }).filter((item) => item.score > 0)
                    .sort((left, right) => right.score - left.score
                      || displayName(entity, left.record).localeCompare(displayName(entity, right.record)))
                    .slice(0, 3).map((item) => item.record);
                }

                function EntityWorkspace({ entity }) {
                  const [records, setRecords] = useState([]);
                  const [query, setQuery] = useState('');
                  const [values, setValues] = useState(() => blankValues(entity));
                  const [editingId, setEditingId] = useState(null);
                  const [fieldErrors, setFieldErrors] = useState({});
                  const [error, setError] = useState('');
                  const [loading, setLoading] = useState(true);
                  const [saving, setSaving] = useState(false);
                  const [selectedRecord, setSelectedRecord] = useState(null);

                  async function loadRecords() {
                    setLoading(true);
                    setError('');
                    try {
                      const result = await apiRequest(entity.operations.list.method, entity.operations.list.path);
                      setRecords(Array.isArray(result) ? result : []);
                    } catch (failure) {
                      setError(failure.message || `${entity.plural} could not be loaded.`);
                    } finally { setLoading(false); }
                  }

                  useEffect(() => { loadRecords(); }, [entity]);

                  function pathOptions(operation, id) {
                    return operation.pathParameter ? { pathParams: { [operation.pathParameter]: id } } : {};
                  }

                  async function editRecord(record) {
                    setError('');
                    try {
                      const operation = entity.operations.get;
                      const selected = await apiRequest(operation.method, operation.path, pathOptions(operation, record.id));
                      setValues(Object.fromEntries(entity.fields.map((field) => [field.name, selected[field.name] ?? ''])));
                      setEditingId(record.id);
                      setFieldErrors({});
                    } catch (failure) { setError(failure.message || `${entity.label} could not be opened.`); }
                  }

                  async function submit(event) {
                    event.preventDefault();
                    const nextErrors = {};
                    for (const field of entity.fields) {
                      if (field.required && !validFieldValue(field, values[field.name])) nextErrors[field.name] = `${field.label} is required`;
                    }
                    setFieldErrors(nextErrors);
                    if (Object.keys(nextErrors).length) return;
                    setSaving(true);
                    setError('');
                    const body = Object.fromEntries(entity.fields.map((field) => [field.name, payloadValue(field, values[field.name])]));
                    try {
                      if (editingId === null) {
                        const operation = entity.operations.create;
                        await apiRequest(operation.method, operation.path, { body });
                      } else {
                        const operation = entity.operations.update;
                        await apiRequest(operation.method, operation.path, { ...pathOptions(operation, editingId), body });
                      }
                      setValues(blankValues(entity));
                      setEditingId(null);
                      setFieldErrors({});
                      await loadRecords();
                    } catch (failure) {
                      if (failure instanceof ApiError) setFieldErrors(failure.fieldErrors || {});
                      setError(failure.message || `${entity.label} could not be saved.`);
                    } finally { setSaving(false); }
                  }

                  async function removeRecord(record) {
                    if (!window.confirm(`Delete ${displayName(entity, record)}? This action cannot be undone.`)) return;
                    setError('');
                    try {
                      const operation = entity.operations.delete;
                      await apiRequest(operation.method, operation.path, pathOptions(operation, record.id));
                      await loadRecords();
                    } catch (failure) { setError(failure.message || `${entity.label} could not be deleted.`); }
                  }

                  function cancelEdit() {
                    setEditingId(null);
                    setValues(blankValues(entity));
                    setFieldErrors({});
                  }

                  if (APP_CONFIG.selectionOnly) {
                    const nameField = entity.fields.find((field) => field.name.toLowerCase() === 'name') || entity.fields[0];
                    function choose(record) {
                      setSelectedRecord(record);
                      window.dispatchEvent(new CustomEvent('factory:entity-selected', {
                        detail: { entity: entity.name, record },
                      }));
                    }
                    function clearSelection() {
                      setSelectedRecord(null);
                      window.dispatchEvent(new CustomEvent('factory:entity-cleared', { detail: { entity: entity.name } }));
                    }
                    return (
                      <section className="figure-selector" aria-labelledby="figure-selector-title">
                        <h2 id="figure-selector-title">Choose a figure</h2>
                        {error && <div className="crud-error" role="alert"><span>{error}</span>
                          <button className="crud-secondary" type="button" onClick={loadRecords}>Try again</button></div>}
                        {loading ? <p className="crud-status" role="status">Loading supported figures…</p>
                          : error ? null
                            : records.length === 0 ? <p className="crud-status crud-empty" role="status">No figures are available.</p>
                            : <div className="figure-selector__options" role="group" aria-label="Supported figures">
                              {records.map((record) => <button className="figure-selector__option" type="button"
                                key={record.id} onClick={() => choose(record)}
                                aria-pressed={selectedRecord?.id === record.id}
                                aria-label={`Choose ${String(record[nameField.name] ?? entity.label)}`}>
                                {String(record[nameField.name] ?? entity.label)}
                              </button>)}
                            </div>}
                        {APP_CONFIG.animatedSelection && <div className="figure-selector__active">
                          <p role="status">{selectedRecord
                            ? `${String(selectedRecord[nameField.name] ?? entity.label)} is walking around the screen.`
                            : 'Choose a figure to start its walk.'}</p>
                          <button className="figure-selector__clear" type="button" onClick={clearSelection}
                            disabled={!selectedRecord}>Clear</button>
                        </div>}
                        /*FIGURE_WANDERER_RENDER*/
                      </section>
                    );
                  }

                  if (APP_CONFIG.searchOnly) {
                    const matches = rankRecords(entity, records, query);
                    const nameField = entity.fields.find((field) => field.name.toLowerCase() === 'name') || entity.fields[0];
                    const photoField = entity.fields.find((field) => /photo|image/i.test(field.name));
                    return (
                      <section className="catalog-search" aria-labelledby="catalog-search-title">
                        <div className="catalog-search__intro"><p className="crud-eyebrow">LOCAL BREED GUIDE</p>
                          <h2 id="catalog-search-title">Find your kind of cat</h2>
                          <p>Describe the traits you want. {APP_CONFIG.appName} ranks the closest matches in its loaded catalog.</p>
                        </div>
                        <label className="catalog-search__label" htmlFor="catalog-search-query">Describe a cat</label>
                        <input id="catalog-search-query" className="catalog-search__input" type="search"
                          placeholder="Try: fluffy, gentle, playful companion" value={query}
                          onChange={(event) => setQuery(event.target.value)} />
                        {error && <div className="crud-error" role="alert"><span>{error}</span>
                          <button className="crud-secondary" type="button" onClick={loadRecords}>Try again</button></div>}
                        <p className="catalog-search__status" role="status">{loading ? 'Loading the breed catalog…'
                          : query.trim() ? `${matches.length} top matches` : `${records.length} breeds ready to explore`}</p>
                        {query.trim() && !loading && matches.length === 0 && <p className="crud-status">No close matches yet. Try describing different traits.</p>}
                        <ol className="catalog-results" aria-label="Top three cat breed recommendations">
                          {matches.map((record) => <li key={record.id}><article className="catalog-card">
                            {photoField && record[photoField.name] && <img className="catalog-card__photo"
                              src={record[photoField.name]} alt={`${record[nameField.name]} cat`} />}
                            <div><h3>{String(record[nameField.name] ?? entity.label)}</h3>
                              {entity.fields.filter((field) => field !== nameField && field !== photoField)
                                .map((field) => <p key={field.name}><b>{field.label}:</b> {String(record[field.name] ?? '')}</p>)}</div>
                          </article></li>)}
                        </ol>
                      </section>
                    );
                  }

                  return (
                    <section className="crud-entity" aria-labelledby={`entity-${entity.label}`}>
                      <div className="crud-entity__heading">
                        <div><p className="crud-eyebrow">COLLECTION</p><h2 id={`entity-${entity.label}`}>{entity.plural}</h2></div>
                        <span className="crud-count" aria-label={`${records.length} ${entity.plural}`}>{records.length}</span>
                      </div>
                      <div className="crud-entity__grid">
                        <form className="crud-form" onSubmit={submit} noValidate>
                          <h3>{editingId === null ? `Add ${entity.label}` : `Edit ${entity.label}`}</h3>
                          {entity.fields.map((field) => <div className="crud-field" key={field.name}>
                            <label htmlFor={`${entity.label}-${field.name}`}>{field.label}</label>
                            {field.type === 'boolean'
                              ? <input id={`${entity.label}-${field.name}`} name={field.name} type="checkbox"
                                  checked={Boolean(values[field.name])} aria-invalid={Boolean(fieldErrors[field.name])}
                                  onChange={(event) => setValues({ ...values, [field.name]: event.target.checked })} />
                              : <input id={`${entity.label}-${field.name}`} name={field.name} type={inputType(field.type)}
                                  step={field.type === 'integer' || field.type === 'long' ? '1' : undefined}
                                  value={values[field.name] ?? ''} aria-invalid={Boolean(fieldErrors[field.name])}
                                  aria-describedby={fieldErrors[field.name] ? `${entity.label}-${field.name}-error` : undefined}
                                  onChange={(event) => setValues({ ...values, [field.name]: event.target.value })} />}
                            {fieldErrors[field.name] && <p className="crud-field__error" id={`${entity.label}-${field.name}-error`}>
                              {fieldErrors[field.name]}</p>}
                          </div>)}
                          <button className="crud-primary" type="submit" disabled={saving}>
                            {saving ? 'Saving…' : editingId === null ? `Add ${sentenceEntity(entity)}` : 'Save changes'}
                          </button>
                          {editingId !== null && <button className="crud-secondary" type="button" onClick={cancelEdit}>Cancel edit</button>}
                        </form>
                        <div className="crud-list">
                          {error && <div className="crud-error" role="alert"><span>{error}</span>
                            <button className="crud-secondary" type="button" onClick={loadRecords}>Try again</button></div>}
                          {loading ? <p className="crud-status" role="status">Loading {entity.plural.toLowerCase()}…</p>
                            : error ? null
                              : records.length === 0 ? <p className="crud-status crud-empty">No {entity.plural.toLowerCase()} yet. Add the first one to begin.</p>
                            : <ul className="crud-records">{records.map((record) => <li className="crud-record" key={record.id}>
                              <div className="crud-record__copy"><h3>{displayName(entity, record)}</h3>
                                {entity.fields.map((field) => <p key={field.name}><span>{field.label}:</span> {String(record[field.name] ?? '')}</p>)}</div>
                              <div className="crud-record__actions">
                                <button className="crud-secondary" type="button" aria-label={`Edit ${displayName(entity, record)}`}
                                  onClick={() => editRecord(record)}>Edit</button>
                                <button className="crud-danger" type="button" aria-label={`Delete ${displayName(entity, record)}`}
                                  onClick={() => removeRecord(record)}>Delete</button>
                              </div>
                            </li>)}</ul>}
                        </div>
                      </div>
                    </section>
                  );
                }

                export function CrudWorkspace() {
                  return <div className="crud-workspaces">{APP_CONFIG.entities.map((entity) =>
                    <EntityWorkspace entity={entity} key={entity.name} />)}</div>;
                }
                export default CrudWorkspace;
                """;
        String importSource = animatedSelection ? "import FigureWanderer from './FigureWanderer.jsx';" : "";
        String renderSource = animatedSelection
                ? "{selectedRecord && <FigureWanderer figureName={String(selectedRecord[nameField.name] ?? entity.label)} />}"
                : "";
        return source.replace("/*FIGURE_WANDERER_IMPORT*/", importSource)
                .replace("/*FIGURE_WANDERER_RENDER*/", renderSource);
    }

    private String stylesSource() {
        return """
                .crud-workspaces { display: grid; gap: 24px; }
                .figure-selector { position: relative; z-index: 4; display: grid; gap: 14px; justify-items: start; }
                .figure-selector h2 { margin: 0; }
                .figure-selector__options { display: flex; flex-wrap: wrap; gap: 10px; }
                .figure-selector__option { min-height: 44px; padding: 10px 18px; border: 1px solid #d6dfd8; border-radius: 999px; background: #fff; color: #23392d; font: inherit; font-weight: 700; cursor: pointer; }
                .figure-selector__option:hover { border-color: #3b765a; background: #edf5ef; }
                .figure-selector__option:focus-visible { outline: 3px solid #6c91ff; outline-offset: 3px; }
                .figure-selector__active { display: flex; align-items: center; gap: 12px; }
                .figure-selector__active p { margin: 0; }
                .figure-selector__clear { min-height: 44px; padding: 10px 20px; border: 1px solid #d6dfd8; border-radius: 999px; background: #23392d; color: #fff; font: inherit; font-weight: 700; cursor: pointer; }
                .figure-selector__clear:disabled { opacity: .48; cursor: not-allowed; }
                .figure-wanderer { position: fixed; z-index: 1; inset: 0; width: 100vw; height: 100vh; height: 100dvh; pointer-events: none; }
                .figure-wanderer canvas { display: block; width: 100%; height: 100%; pointer-events: none; }
                .catalog-search { max-width: 860px; margin: 0 auto; padding: clamp(20px, 5vw, 48px); border: 1px solid #e1e7e1; border-radius: 24px; background: #fff; box-shadow: 0 16px 55px #1937290d; }
                .catalog-search__intro { margin-bottom: 30px; text-align: center; }
                .catalog-search__intro h2 { margin: 8px 0; font-size: clamp(1.7rem, 5vw, 2.5rem); }
                .catalog-search__intro p:last-child { color: #64736a; }
                .catalog-search__label { display: block; margin-bottom: 8px; font-weight: 700; }
                .catalog-search__input { width: 100%; min-height: 56px; padding: 14px 18px; border: 1px solid #b9c9bd; border-radius: 14px; font: inherit; font-size: 1.05rem; }
                .catalog-search__input:focus-visible { outline: 3px solid #6c91ff; outline-offset: 2px; }
                .catalog-search__status { min-height: 1.5em; margin: 12px 0; color: #536159; }
                .catalog-results { display: grid; gap: 14px; margin: 22px 0 0; padding: 0; list-style: none; }
                .catalog-card { display: grid; grid-template-columns: minmax(100px, 170px) 1fr; gap: 18px; padding: 16px; border: 1px solid #e5ebe5; border-radius: 16px; }
                .catalog-card__photo { width: 100%; aspect-ratio: 4 / 3; object-fit: cover; border-radius: 11px; background: #edf2ee; }
                .catalog-card h3 { margin: 2px 0 9px; font-size: 1.2rem; }
                .catalog-card p { margin: 5px 0; color: #5d6a64; font-size: .9rem; }
                .crud-entity { padding: clamp(18px, 3vw, 30px); border: 1px solid #e1e7e1; border-radius: 20px; background: #fff; box-shadow: 0 12px 40px #1937290a; }
                .crud-entity__heading { display: flex; justify-content: space-between; align-items: center; margin-bottom: 22px; }
                .crud-entity__heading h2 { margin: 0; font-size: 1.45rem; }
                .crud-eyebrow { margin: 0 0 7px; color: #39765c; font-size: .7rem; font-weight: 800; letter-spacing: .14em; }
                .crud-count { display: grid; min-width: 46px; height: 46px; padding: 0 9px; place-items: center; border-radius: 24px; background: #e4efe7; color: #245c43; font-weight: 800; }
                .crud-entity__grid { display: grid; grid-template-columns: minmax(230px, 310px) minmax(0, 1fr); gap: 22px; align-items: start; }
                .crud-form, .crud-list { min-width: 0; }
                .crud-form { padding: 20px; border-radius: 15px; background: #f5f7f3; }
                .crud-form h3 { margin: 0 0 17px; font-size: 1.1rem; }
                .crud-field { margin-bottom: 14px; }
                .crud-field label { display: block; margin-bottom: 6px; font-size: .87rem; font-weight: 700; }
                .crud-field input:not([type='checkbox']) { width: 100%; min-height: 42px; padding: 9px 11px; border: 1px solid #ccd7ce; border-radius: 9px; background: #fff; }
                .crud-field input:focus-visible, .crud-form button:focus-visible, .crud-record button:focus-visible { outline: 3px solid #6c91ff; outline-offset: 2px; }
                .crud-field input[aria-invalid='true'] { border-color: #b3323b; }
                .crud-field__error { margin: 5px 0 0; color: #a52a35; font-size: .82rem; }
                .crud-primary, .crud-secondary, .crud-danger { min-height: 39px; padding: 8px 12px; border: 0; border-radius: 9px; font: inherit; font-size: .86rem; font-weight: 700; cursor: pointer; }
                .crud-primary { width: 100%; margin-top: 6px; background: #245f45; color: #fff; }
                .crud-secondary { background: #edf2ee; color: #344c3e; }
                .crud-danger { background: #fff0ef; color: #a52a35; }
                .crud-status { padding: 18px; border-radius: 12px; background: #f4f7f4; color: #536159; }
                .crud-empty { border: 1px dashed #c8d7cb; text-align: center; }
                .crud-error { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 14px; padding: 12px; border-radius: 10px; background: #fff1ef; color: #8e2630; }
                .crud-records { display: grid; gap: 11px; margin: 0; padding: 0; list-style: none; }
                .crud-record { display: flex; justify-content: space-between; align-items: center; gap: 14px; padding: 15px; border: 1px solid #e5ebe5; border-radius: 13px; }
                .crud-record__copy { min-width: 0; }
                .crud-record__copy h3 { margin: 0 0 7px; overflow-wrap: anywhere; }
                .crud-record__copy p { margin: 3px 0; color: #5d6a64; font-size: .87rem; overflow-wrap: anywhere; }
                .crud-record__copy p span { font-weight: 700; }
                .crud-record__actions { display: flex; flex: 0 0 auto; gap: 7px; }
                @media (max-width: 760px) {
                  .catalog-card { grid-template-columns: 1fr; }
                  .catalog-card__photo { max-height: 220px; }
                  .crud-entity__grid { grid-template-columns: 1fr; }
                  .crud-record { align-items: flex-start; flex-wrap: wrap; }
                  .crud-record__actions { width: 100%; justify-content: flex-end; }
                }
                """;
    }
}
