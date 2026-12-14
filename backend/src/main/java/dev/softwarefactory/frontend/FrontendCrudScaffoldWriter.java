package dev.softwarefactory.frontend;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.softwarefactory.backend.BackendNames;
import dev.softwarefactory.planning.ImplementationPlan;
import dev.softwarefactory.planning.ImplementationPlan.ApiOperation;
import dev.softwarefactory.planning.ImplementationPlan.PlannedEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Derives the repeatable CRUD interaction layer from the validated plan and shared API contract. */
@Component
public class FrontendCrudScaffoldWriter {
    private static final String CONFIG = "frontend/src/crudConfig.js";
    private static final String WORKSPACE = "frontend/src/CrudWorkspace.jsx";
    private static final String STYLES = "frontend/src/CrudWorkspace.css";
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
            if (!operations.keySet().containsAll(List.of("list", "get", "create", "update", "delete"))) {
                throw new IllegalArgumentException("The shared plan must include list, get, create, update, and delete operations for "
                        + entity.name() + ".");
            }
            List<Map<String, Object>> fields = entity.fields().stream().map(field -> Map.<String, Object>of(
                    "name", field.name(), "label", label(field.name()), "type", BackendNames.normalizeType(field.type()),
                    "required", !field.optional())).toList();
            entities.add(Map.of("name", entity.name(), "label", entity.name(), "plural", plural(entity.name()),
                    "fields", fields, "operations", operations));
        }
        Map<String, Object> config = Map.of("appName", plan.appName(), "purpose", plan.purpose(),
                "pages", plan.pages().stream().map(page -> Map.of("name", page.name(), "description", page.description())).toList(),
                "entities", entities);
        try {
            String configSource = "export const APP_CONFIG = Object.freeze(" + json.writeValueAsString(config) + ");\n";
            return Map.of(CONFIG, configSource, WORKSPACE, workspaceSource(), STYLES, stylesSource());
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

    private String workspaceSource() {
        return """
                import { useEffect, useState } from 'react';
                import { ApiError, apiRequest } from './api.js';
                import { APP_CONFIG } from './crudConfig.js';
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

                function EntityWorkspace({ entity }) {
                  const [records, setRecords] = useState([]);
                  const [values, setValues] = useState(() => blankValues(entity));
                  const [editingId, setEditingId] = useState(null);
                  const [fieldErrors, setFieldErrors] = useState({});
                  const [error, setError] = useState('');
                  const [loading, setLoading] = useState(true);
                  const [saving, setSaving] = useState(false);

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
    }

    private String stylesSource() {
        return """
                .crud-workspaces { display: grid; gap: 24px; }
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
                  .crud-entity__grid { grid-template-columns: 1fr; }
                  .crud-record { align-items: flex-start; flex-wrap: wrap; }
                  .crud-record__actions { width: 100%; justify-content: flex-end; }
                }
                """;
    }
}
