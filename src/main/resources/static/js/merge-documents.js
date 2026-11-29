/* Merge Documents — client-side folder merge with file/folder tree selection */
(function () {
    'use strict';

    var SEPARATOR = '------------------------------------------------------------------------------------';

    var entries = [];
    var currentTree = null;

    var pickBtn, folderInput, saveBtn, output;
    var cbSeparator, cbFileName, cbRelPath;
    var treeModal, treeContainer, treeCloseBtn, treeCancelBtn, treeLoadBtn, treeCount;

    document.addEventListener('DOMContentLoaded', function () {
        pickBtn       = document.getElementById('pickFolderBtn');
        folderInput   = document.getElementById('folderInput');
        saveBtn       = document.getElementById('saveBtn');
        output        = document.getElementById('output');
        cbSeparator   = document.getElementById('cbSeparator');
        cbFileName    = document.getElementById('cbFileName');
        cbRelPath     = document.getElementById('cbRelPath');
        treeModal     = document.getElementById('treeModal');
        treeContainer = document.getElementById('treeContainer');
        treeCloseBtn  = document.getElementById('treeCloseBtn');
        treeCancelBtn = document.getElementById('treeCancelBtn');
        treeLoadBtn   = document.getElementById('treeLoadBtn');
        treeCount     = document.getElementById('treeCount');

        pickBtn.addEventListener('click', function () { folderInput.click(); });
        folderInput.addEventListener('change', onFolderChange);

        cbSeparator.addEventListener('change', render);
        cbFileName.addEventListener('change', render);
        cbRelPath.addEventListener('change', render);

        output.addEventListener('input', function () {
            autoResize();
            updateSaveState();
        });
        saveBtn.addEventListener('click', onSave);

        treeCloseBtn.addEventListener('click', closeTreeModal);
        treeCancelBtn.addEventListener('click', closeTreeModal);
        treeLoadBtn.addEventListener('click', onTreeLoad);
        treeModal.addEventListener('click', function (e) {
            if (e.target === treeModal) closeTreeModal();
        });
        document.addEventListener('keydown', function (e) {
            if (e.key === 'Escape' && treeModal && !treeModal.hasAttribute('hidden')) closeTreeModal();
        });
    });

    /* ---------- Merge text generation ---------- */

    function generateMergedText() {
        var useSep  = cbSeparator.checked;
        var useName = cbFileName.checked;
        var usePath = cbRelPath.checked;

        var blocks = [];
        for (var i = 0; i < entries.length; i++) {
            var e = entries[i];
            var parts = [];
            if (useSep)  parts.push(SEPARATOR);
            if (usePath) parts.push(e.relativePath);
            if (useName) parts.push(e.fileName);
            parts.push(e.rawContent);
            blocks.push(parts.join('\n'));
        }
        return blocks.join('\n');
    }

    function render() {
        output.value = generateMergedText();
        autoResize();
        updateSaveState();
    }

    /* Save is enabled whenever there is text (merged content or manual edits) */
    function updateSaveState() {
        saveBtn.disabled = !output.value.trim();
    }

    function autoResize() {
        output.style.height = 'auto';
        output.style.height = output.scrollHeight + 'px';
    }

    /* ---------- Binary detection & file reading ---------- */

    function isBinary(bytes) {
        var limit = Math.min(bytes.length, 8192);
        for (var i = 0; i < limit; i++) {
            if (bytes[i] === 0) return true;
        }
        return false;
    }

    function readEntry(file) {
        return file.arrayBuffer().then(function (buf) {
            var bytes = new Uint8Array(buf);
            if (isBinary(bytes)) {
                console.warn('Skipped binary file: ' + (file.webkitRelativePath || file.name));
                return;
            }
            var text = new TextDecoder('utf-8').decode(bytes);
            entries.push({
                rawContent: text,
                fileName: file.name,
                relativePath: file.webkitRelativePath || file.name
            });
        });
    }

    function readFilesAndRender(files) {
        entries = [];
        var promises = [];
        for (var i = 0; i < files.length; i++) {
            promises.push(readEntry(files[i]));
        }
        Promise.all(promises).then(render).catch(function (err) {
            console.error('Error reading files:', err);
            render();
        });
    }

    /* ---------- Folder change → tree modal or fallback ---------- */

    function onFolderChange() {
        var files = folderInput.files;
        if (!files || files.length === 0) return;
        showTreeModal(files);
        folderInput.value = '';
    }

    /* ---------- Tree building ---------- */

    function buildTree(files) {
        var root = { name: '', path: '', type: 'dir', children: {}, file: null, checkbox: null, parent: null };
        for (var i = 0; i < files.length; i++) {
            var f = files[i];
            var parts = f.webkitRelativePath.split('/');
            var node = root;
            var pathAccum = '';
            for (var j = 0; j < parts.length; j++) {
                pathAccum = pathAccum ? pathAccum + '/' + parts[j] : parts[j];
                var isFile = (j === parts.length - 1);
                if (!node.children[parts[j]]) {
                    node.children[parts[j]] = {
                        name: parts[j],
                        path: pathAccum,
                        type: isFile ? 'file' : 'dir',
                        children: {},
                        file: isFile ? f : null,
                        checkbox: null,
                        parent: node
                    };
                }
                node = node.children[parts[j]];
            }
        }
        var rootKeys = Object.keys(root.children);
        return rootKeys.length === 1 ? root.children[rootKeys[0]] : root;
    }

    /* ---------- Tree rendering ---------- */

    function renderTreeNodes(node, container, depth) {
        var keys = Object.keys(node.children);
        keys.sort(function (a, b) {
            var ca = node.children[a], cb = node.children[b];
            if (ca.type !== cb.type) return ca.type === 'dir' ? -1 : 1;
            return a.toLowerCase().localeCompare(b.toLowerCase());
        });

        var ul = document.createElement('ul');
        ul.className = 'tree-list';

        for (var i = 0; i < keys.length; i++) {
            var key = keys[i];
            var child = node.children[key];

            var li = document.createElement('li');
            li.className = 'tree-item ' + child.type;

            var row = document.createElement('div');
            row.className = 'tree-row';
            row.style.paddingLeft = (depth * 18 + 8) + 'px';

            var cb = document.createElement('input');
            cb.type = 'checkbox';
            cb.className = 'tree-cb';
            cb.checked = true;
            child.checkbox = cb;
            row.appendChild(cb);

            if (child.type === 'dir') {
                var toggle = document.createElement('span');
                toggle.className = 'tree-toggle';
                toggle.textContent = '\u25B6';
                row.appendChild(toggle);

                var dirLabel = document.createElement('span');
                dirLabel.className = 'tree-name';
                dirLabel.textContent = child.name;
                row.appendChild(dirLabel);

                var childWrap = document.createElement('div');
                childWrap.className = 'tree-children';
                childWrap.hidden = true;
                renderTreeNodes(child, childWrap, depth + 1);

                li.appendChild(row);
                li.appendChild(childWrap);
                ul.appendChild(li);

                (function (tw, tg, ch) {
                    function toggleExpand(e) {
                        if (e) e.stopPropagation();
                        tw.hidden = !tw.hidden;
                        tg.textContent = tw.hidden ? '\u25B6' : '\u25BC';
                    }
                    tg.addEventListener('click', toggleExpand);
                    dirLabel.addEventListener('click', toggleExpand);
                })(childWrap, toggle, child);

                (function (cbRef, childRef) {
                    cbRef.addEventListener('change', function () {
                        cbRef.indeterminate = false;
                        setDescendantCheck(childRef, cbRef.checked);
                        updateAncestorCheck(node);
                        updateTreeCount();
                    });
                })(cb, child);
            } else {
                var spacer = document.createElement('span');
                spacer.className = 'tree-toggle-spacer';
                row.appendChild(spacer);

                var fileLabel = document.createElement('span');
                fileLabel.className = 'tree-name';
                fileLabel.textContent = child.name;
                row.appendChild(fileLabel);

                li.appendChild(row);
                ul.appendChild(li);

                cb.addEventListener('change', function () {
                    updateAncestorCheck(node);
                    updateTreeCount();
                });
            }
        }

        container.appendChild(ul);
    }

    /* ---------- Checkbox propagation ---------- */

    function setDescendantCheck(node, checked) {
        var keys = Object.keys(node.children);
        for (var i = 0; i < keys.length; i++) {
            var child = node.children[keys[i]];
            if (child.checkbox) {
                child.checkbox.checked = checked;
                child.checkbox.indeterminate = false;
            }
            if (child.type === 'dir') setDescendantCheck(child, checked);
        }
    }

    function updateAncestorCheck(node) {
        var current = node;
        while (current && current.checkbox) {
            var keys = Object.keys(current.children);
            var checkedCount = 0, total = 0;
            for (var i = 0; i < keys.length; i++) {
                var child = current.children[keys[i]];
                if (child.checkbox) {
                    total++;
                    if (child.checkbox.checked) checkedCount++;
                }
            }
            if (checkedCount === 0) {
                current.checkbox.checked = false;
                current.checkbox.indeterminate = false;
            } else if (checkedCount === total) {
                current.checkbox.checked = true;
                current.checkbox.indeterminate = false;
            } else {
                current.checkbox.checked = false;
                current.checkbox.indeterminate = true;
            }
            current = current.parent;
        }
    }

    /* ---------- Selection collection ---------- */

    function countSelectedFiles(node) {
        var count = 0;
        var keys = Object.keys(node.children);
        for (var i = 0; i < keys.length; i++) {
            var child = node.children[keys[i]];
            if (child.type === 'file') {
                if (child.checkbox && child.checkbox.checked) count++;
            } else {
                count += countSelectedFiles(child);
            }
        }
        return count;
    }

    function collectSelectedFiles(node, result) {
        var keys = Object.keys(node.children);
        for (var i = 0; i < keys.length; i++) {
            var child = node.children[keys[i]];
            if (child.type === 'file') {
                if (child.checkbox && child.checkbox.checked) result.push(child.file);
            } else {
                collectSelectedFiles(child, result);
            }
        }
    }

    function updateTreeCount() {
        var n = currentTree ? countSelectedFiles(currentTree) : 0;
        treeCount.textContent = 'Выбрано: ' + n;
        treeLoadBtn.disabled = n === 0;
    }

    /* ---------- Tree modal control ---------- */

    function showTreeModal(files) {
        currentTree = buildTree(files);
        treeContainer.innerHTML = '';
        renderTreeNodes(currentTree, treeContainer, 0);
        updateTreeCount();
        treeModal.removeAttribute('hidden');
    }

    function closeTreeModal() {
        treeModal.setAttribute('hidden', '');
        treeContainer.innerHTML = '';
        currentTree = null;
    }

    function onTreeLoad() {
        if (!currentTree) return;
        var selected = [];
        collectSelectedFiles(currentTree, selected);
        console.log('onTreeLoad: selected', selected.length, 'files');
        closeTreeModal();
        if (selected.length === 0) return;
        readFilesAndRender(selected);
    }

    /* ---------- Debug helpers ---------- */

    function logSelection() {
        if (!currentTree) return;
        var selected = [];
        collectSelectedFiles(currentTree, selected);
        console.log('Selected files:', selected.length, selected.map(function (f) { return f.webkitRelativePath || f.name; }));
    }

    /* ---------- Save ---------- */

    function onSave() {
        var content = output.value;
        if (!content) return;
        var blob = new Blob([content], { type: 'text/plain;charset=utf-8' });
        var url = URL.createObjectURL(blob);
        var a = document.createElement('a');
        a.href = url;
        a.download = 'merged_documents.txt';
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        URL.revokeObjectURL(url);
    }
})();
