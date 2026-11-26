/**
 * app.js — Application entry point
 *
 * Imports all modules, instantiates them in the correct order, wires model
 * events to view updates, and provides the initial render.
 *
 * Module dependency graph:
 *
 *   constants ─────────────────────────────────────────┐
 *       │                                               │
 *   document-model                                    block-renderer
 *       │                                               │
 *   page-view ─── block-renderer                      page-view
 *       │                                               │
 *   distance-indicators                               selection
 *       │                                               │
 *   selection ─── block-drag ─── block-resize ─── block-edit
 *       │                                               │
 *   toolbar-controller ─── left-panel-controller     json-serializer
 *                                                       │
 *                                                     app.js
 */

import { DocumentModel }       from './document-model.js';
import { PageView }            from './page-view.js';
import { DistanceIndicators }  from './distance-indicators.js';
import { SelectionManager }    from './selection.js';
import { BlockDrag }           from './block-drag.js';
import { BlockResize }         from './block-resize.js';
import { BlockEdit }           from './block-edit.js';
import { ToolbarController }   from './toolbar-controller.js';
import { LeftPanelController } from './left-panel-controller.js';
import { ContextMenu }         from './context-menu.js';
import { exposeGlobalExport }  from './json-serializer.js';

/**
 * Initialise the application.
 * Called on $(document).ready().
 */
function init() {
    // ── Core model ──
    const model = new DocumentModel();

    // ── Page view (owns BlockRenderer) ──
    const $page    = $('#page');
    const pageView = new PageView($page, model);

    // ── Distance indicators ──
    const indicators = new DistanceIndicators($page);

    // ── Selection manager ──
    const selection = new SelectionManager(model, pageView, indicators);

    // ── Interaction handlers ──
    new BlockDrag(model, pageView, selection, indicators);
    new BlockResize(model, pageView, indicators);
    new BlockEdit(model, pageView, selection);

    // ── Toolbar ──
    const $toolbar = $('#toolbar');
    const toolbar  = new ToolbarController($toolbar, model, pageView);

    // ── Left panel ──
    const $panel = $('#left-panel');
    new LeftPanelController($panel, model, pageView, selection, indicators);

    // ── Context menu (reusable, currently wired to all blocks) ──
    const contextMenu = new ContextMenu();

    $page.on('contextmenu', '.block', (e) => {
        e.preventDefault();
        const id = $(e.currentTarget).data('block-id');
        contextMenu.show(e.clientX, e.clientY, [
            {
                label:  'Удалить',
                action: () => model.removeBlock(id)
            }
        ]);
    });

    // ── Model event wiring ──

    // 'select' → update selection visuals, indicators, and toolbar sync
    model.on('select', (id) => {
        selection.onSelectionChange(id);
        toolbar.syncToolbar();
    });

    // 'change' → for remove events, clean up DOM; for add/update, re-render
    model.on('change', (info) => {
        if (info.type === 'remove') {
            pageView.removeBlock(info.id);
            indicators.hide();
        } else if (info.type === 'add') {
            pageView.renderAll();
            indicators.show(info.block);
        }
        // 'update' events are handled directly by the interaction modules
        // (they call pageView.renderBlock() for live feedback).
    });

    // ── Empty-page click → deselect ──
    pageView.bindEmptyClick(() => {
        selection.deselect();
    });

    // ── Expose JSON export for debugging / future upload ──
    exposeGlobalExport(model);

    // ── Initial render ──
    pageView.renderAll();
    toolbar.syncToolbar();

    console.log('DocumentTools editor initialised.');
    console.log('Tip: call exportDocument() in the console to inspect the document JSON.');
}

// ── Boot ──
$(document).ready(init);
