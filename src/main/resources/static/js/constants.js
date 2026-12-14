/**
 * constants.js — Application-wide constants
 *
 * Centralises dimensions, colors, font lists, and default block style so that
 * every module imports from a single source of truth.
 */

/** A4 page size at 96 DPI (pixels) */
export const PAGE_WIDTH  = 794;
export const PAGE_HEIGHT = 1123;

/** Pixels per millimetre (for future PDF / measurement features) */
export const PX_PER_MM = 96 / 25.4;
export const UNIT = 'px';

/** Block size constraints */
export const MIN_BLOCK_WIDTH      = 40;
export const MIN_BLOCK_HEIGHT     = 30;
export const DEFAULT_BLOCK_WIDTH  = 200;
export const DEFAULT_BLOCK_HEIGHT = 60;

/** Default position for new blocks (offset from page top-left) */
export const DEFAULT_BLOCK_X = 40;
export const DEFAULT_BLOCK_Y = 40;

/** Available font families */
export const FONT_FAMILIES = ['Times New Roman', 'Courier New'];

/** Available font sizes (pt-like scale used as px in browser) */
export const FONT_SIZES = [8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 32, 36, 48, 72];

/** Line-spacing multipliers */
export const LINE_SPACINGS = [1.0, 1.15, 1.5, 2.0];

/** Color palette for the color-picker popovers */
export const COLOR_PALETTE = [
    'transparent', '#FFFFFF', '#000000', '#333333', '#666666', '#999999',
    '#FF0000', '#DC143C', '#FF4500', '#FF8C00', '#FFD700', '#FFFF00',
    '#00FF00', '#008000', '#00CED1', '#1E90FF', '#0000FF', '#4B0082',
    '#FF00FF', '#800080', '#A8D8EA', '#ADD8E6', '#F0E68C', '#FFE4E1'
];

/** Default block-level properties */
export const DEFAULT_EDITABLE          = true;
export const DEFAULT_OPACITY           = 100;
export const DEFAULT_REPEAT_IN_DOCUMENT = false;

/** Page orientation */
export const DEFAULT_ORIENTATION = 'portrait'; // 'portrait' | 'landscape'

/** Table defaults */
export const DEFAULT_BORDER_WIDTH = 1;
export const DEFAULT_TABLE_ROWS  = 3;
export const DEFAULT_TABLE_COLS  = 2;

/** Schema version */
export const SCHEMA_VERSION = '2.0';

/**
 * Default style applied to every new block.
 * Each property can be overridden per-block via DocumentModel.updateBlock().
 */
export const DEFAULT_STYLE = {
    fontFamily:    'Times New Roman',
    fontSize:      14,
    bold:          false,
    italic:        false,
    underline:     false,
    strikethrough: false,
    align:         'left',   // 'left' | 'center' | 'right' | 'justify'
    lineSpacing:   1.0,
    bgColor:       'transparent',
    textColor:     '#333333'
};
