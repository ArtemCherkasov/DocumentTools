/**
 * app.js — Application entry point
 *
 * Imports all modules, instantiates them in the correct order, wires model
 * events to view updates, and provides the initial render.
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
import { buildBlockMenu, buildPageMenu } from './context-menu-builders.js';
import { NewDocumentModal }    from './new-document-modal.js';
import { exposeGlobalExport }  from './json-serializer.js';

function init() {
    // ── Core model ──
    const model = new DocumentModel();

    // ── Page view (multi-page, owns BlockRenderers) ──
    const $container = $('#pages-container');
    const pageView   = new PageView($container, model);

    // ── Distance indicators (needs pageView for multi-page) ──
    const indicators = new DistanceIndicators(pageView);

    // ── Selection manager ──
    const selection = new SelectionManager(model, pageView, indicators);

    // ── Interaction handlers ──
    new BlockDrag(model, pageView, selection, indicators);
    new BlockResize(model, pageView, indicators);
    new BlockEdit(model, pageView, selection);

    // ── Toolbar ──
    const $toolbar = $('#toolbar');
    const toolbar  = new ToolbarController($toolbar, model, pageView);

    // ── New document modal ──
    const newDocumentModal = new NewDocumentModal(model, pageView);

    // ── Left panel ──
    const $panel = $('#left-panel');
    new LeftPanelController($panel, model, pageView, selection, indicators, newDocumentModal);

    // ── Context menu (reusable) ──
    const contextMenu = new ContextMenu();

    // Block context menu (right-click on a block)
    $container.on('contextmenu', '.block', (e) => {
        e.preventDefault();
        const id = $(e.currentTarget).data('block-id');
        const block = model.getBlock(id);
        if (!block) return;
        const items = buildBlockMenu(model, block, pageView);
        contextMenu.show(e.clientX, e.clientY, items);
    });

    // Page context menu (right-click on empty page area)
    $container.on('contextmenu', '.page', (e) => {
        // Only fire if clicking directly on the page, not on a block
        if (e.target !== e.currentTarget) return;
        e.preventDefault();
        const pageId = $(e.currentTarget).data('page-id');
        const items = buildPageMenu(model, pageId);
        contextMenu.show(e.clientX, e.clientY, items);
    });

    // ── Model event wiring ──

    // ── Undo/Redo keyboard shortcuts ──
    $(document).on('keydown', (e) => {
        if ($(e.target).is('.block.editing, .block-table-cell.editing, input, textarea, select')) return;

        if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
            e.preventDefault();
            const ok = e.shiftKey ? model.redo() : model.undo();
            if (ok) {
                selection.deselect();
                indicators.hide();
                toolbar.syncToolbar();
            }
        }
    });

    model.on('select', (id) => {
        selection.onSelectionChange(id);
        toolbar.syncToolbar();
    });

    model.on('change', (info) => {
        if (info.type === 'remove') {
            pageView.removeBlock(info.id);
            indicators.hide();
        } else if (info.type === 'add') {
            pageView.renderAll();
            indicators.show(info.block);
        } else if (info.type === 'page-add' || info.type === 'page-remove') {
            pageView.renderPages();
        } else if (info.type === 'page-update') {
            pageView.updatePageGeometry(info.page.id);
            pageView.renderAll();
        } else if (info.type === 'load') {
            pageView.renderPages();
        }
        // 'update' events are handled directly by the interaction modules
    });

    model.on('select-page', () => {
        pageView.renderAll();
    });

    // ── Empty-page click → deselect + set active page ──
    pageView.bindEmptyClick(() => {
        selection.deselect();
    });

    // ── Expose JSON export for debugging ──
    exposeGlobalExport(model);

    // ── Initial render ──
    pageView.renderPages();
    toolbar.syncToolbar();

    console.log('DocumentTools editor initialised.');
    console.log('Tip: call exportDocument() in the console to inspect the document JSON.');
}

$(document).ready(init);
