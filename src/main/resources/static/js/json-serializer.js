/**
 * json-serializer.js — Document serialisation for future server upload
 *
 * Builds a clean JSON structure from the DocumentModel.  The shape is
 * designed to be directly POST-able to a backend endpoint:
 *
 *   POST /api/documents
 *   Content-Type: application/json
 *   Body: serializeDocument(model)
 *
 * The actual upload (AJAX call) is intentionally NOT implemented here —
 * this module only prepares the data.  When the backend endpoint is ready,
 * a thin wrapper can call $.ajax({ url, data: getSerializedJSON(model) }).
 */

/**
 * Build a plain JS object representing the full document.
 * @param   {DocumentModel} model
 * @returns {Object} document JSON structure
 */
export function serializeDocument(model) {
    return model.toJSON();
}

/**
 * Build a JSON string ready for transmission.
 * @param   {DocumentModel} model
 * @returns {string} pretty-printed JSON
 */
export function getSerializedJSON(model) {
    return JSON.stringify(serializeDocument(model), null, 2);
}

/**
 * Copy the full document JSON to the system clipboard.
 * Uses the async Clipboard API with a fallback to a temporary textarea.
 * @param   {DocumentModel} model
 * @returns {Promise<boolean>} true if copy succeeded
 */
export async function copyJsonToClipboard(model) {
    const json = getSerializedJSON(model);
    try {
        await navigator.clipboard.writeText(json);
        return true;
    } catch (e) {
        // Fallback for older browsers / non-secure contexts
        const $ta = $('<textarea>')
            .val(json)
            .css({ position: 'fixed', left: '-9999px' })
            .appendTo('body');
        $ta[0].select();
        const ok = document.execCommand('copy');
        $ta.remove();
        return ok;
    }
}

/**
 * Convenience: expose a global debug function so the browser console can
 * inspect the current document state:  console.log(exportDocument())
 * @param {DocumentModel} model
 */
export function exposeGlobalExport(model) {
    window.exportDocument = () => serializeDocument(model);
    window.exportDocumentJSON = () => getSerializedJSON(model);
}
