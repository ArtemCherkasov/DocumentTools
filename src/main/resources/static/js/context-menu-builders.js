/**
 * context-menu-builders.js — Build context menu items for each block type
 *
 * Parent: buildBlockMenuItems — base items for ALL blocks (all isActive = true).
 * Children: buildTextBlockMenu, buildImageBlockMenu, buildTableBlockMenu,
 *           buildPageMenu — add type-specific items or deactivate inapplicable ones.
 */

/**
 * Base items common to all block types.
 * All items have isActive = true by default (parent class).
 */
function buildBlockMenuItems(model, block, pageView) {
    return [
        {
            id:            'editable',
            label:         'Редактировать',
            type:          'checkbox',
            checkboxSide:  'left',
            checked:       block.editable,
            action:        (checked) => {
                model.updateBlock(block.id, { editable: checked });
                pageView.renderAll();
            }
        },
        {
            id:       'opacity',
            label:    'Прозрачность',
            type:     'slider',
            min:      0,
            max:      100,
            value:    block.opacity ?? 100,
            onChange: (val) => {
                model.updateBlock(block.id, { opacity: val });
                pageView.renderBlock(block.id);
            }
        },
        {
            id:     'delete',
            label:  'Удалить',
            action: () => model.removeBlock(block.id)
        }
    ];
}

/**
 * Text block menu — base items, all active.
 */
export function buildTextBlockMenu(model, block, pageView) {
    return buildBlockMenuItems(model, block, pageView);
}

/**
 * Image block menu — "Повторить в документе" checkbox + base items.
 */
export function buildImageBlockMenu(model, block, pageView) {
    const baseItems = buildBlockMenuItems(model, block, pageView);

    return [
        {
            id:            'repeat',
            label:         'Повторить в документе',
            type:          'checkbox',
            checkboxSide:  'left',
            checked:       block.repeatInDocument,
            action:        (checked) => {
                model.updateBlock(block.id, { repeatInDocument: checked });
                pageView.renderAll();
            }
        },
        ...baseItems
    ];
}

/**
 * Table block menu — table-specific items + base items.
 */
export function buildTableBlockMenu(model, block, pageView) {
    const baseItems = buildBlockMenuItems(model, block, pageView);

    return [
        {
            id:     'addRow',
            label:  'Добавить строку',
            action: () => {
                model.addTableRow(block.id);
                pageView.renderBlock(block.id);
            }
        },
        {
            id:     'deleteRow',
            label:  'Удалить строку',
            action: () => {
                model.removeTableRow(block.id);
                pageView.renderBlock(block.id);
            }
        },
        {
            id:     'addCol',
            label:  'Добавить столбец',
            action: () => {
                model.addTableColumn(block.id);
                pageView.renderBlock(block.id);
            }
        },
        {
            id:     'deleteCol',
            label:  'Удалить столбец',
            action: () => {
                model.removeTableColumn(block.id);
                pageView.renderBlock(block.id);
            }
        },
        {
            id:       'borders',
            label:    'Оформление границ',
            type:     'slider',
            min:      0,
            max:      10,
            value:    block.borderWidth ?? 1,
            onChange: (val) => {
                model.updateBlock(block.id, { borderWidth: val });
                pageView.renderBlock(block.id);
            }
        },
        ...baseItems
    ];
}

/**
 * Page context menu — orientation submenu.
 * Shown on right-click of empty page area.
 */
export function buildPageMenu(model, pageId) {
    const page = model.getPage(pageId);
    const currentOrientation = page ? page.orientation : 'portrait';

    return [
        {
            id:      'orientation',
            label:   'Ориентация',
            type:    'submenu',
            submenu: [
                {
                    id:       'portrait',
                    label:    'Книжная',
                    isActive: currentOrientation !== 'portrait',
                    action:   () => model.setOrientation(pageId, 'portrait')
                },
                {
                    id:       'landscape',
                    label:    'Альбомная',
                    isActive: currentOrientation !== 'landscape',
                    action:   () => model.setOrientation(pageId, 'landscape')
                }
            ]
        },
        {
            id:     'delete',
            label:  'Удалить',
            action: () => model.removePage(pageId)
        }
    ];
}

/**
 * Dispatcher — returns the appropriate menu items based on block type.
 */
export function buildBlockMenu(model, block, pageView) {
    switch (block.type) {
        case 'image':
            return buildImageBlockMenu(model, block, pageView);
        case 'table':
            return buildTableBlockMenu(model, block, pageView);
        default:
            return buildTextBlockMenu(model, block, pageView);
    }
}
