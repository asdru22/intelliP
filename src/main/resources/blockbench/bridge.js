// Injected into Blockbench's web app (web.blockbench.net) by intelliP's BlockbenchPanel after each page load.
// The IDE opens a model through Blockbench's own Java block/item codec (Codecs.java_block), hands it the textures the
// model names as data URLs (the web app has no file system), and watches the project: edits come back as the model
// compiled by the same codec, painted textures as PNG base64. Messages go to Java through JCEF's window.cefQuery.
(function () {
    if (window.__intellip) {
        return;
    }

    function send(message) {
        window.cefQuery({
            request: JSON.stringify(message),
            persistent: false,
            onSuccess: function () {},
            onFailure: function () {}
        });
    }

    function appReady() {
        return typeof Blockbench !== 'undefined' && Blockbench.setup_successful
            && typeof Codecs !== 'undefined' && Codecs.java_block
            && typeof setupProject === 'function' && typeof ModelProject !== 'undefined'
            && typeof BarItems !== 'undefined' && typeof compileJSON === 'function';
    }

    // Keys Blockbench adds to every model it writes; they stay out unless the file had them.
    const ADDED_KEYS = ['credit', 'format_version'];

    const state = {
        // Set while a model is being opened: nothing is reported meanwhile.
        loading: false,
        // The model as last opened from the IDE.
        original: null,
        // The model as last reported, as Blockbench writes it.
        last: null,
        // texture uuid → the image last loaded or reported, to tell paint from Blockbench's own bookkeeping.
        images: {}
    };

    function hasProject() {
        return typeof Project !== 'undefined' && Project && typeof Format !== 'undefined' && Format
            && Format.id === 'java_block';
    }

    // {@code block/stone} → {@code minecraft:block/stone}; null for textures without a resource location.
    function location(texture) {
        if (!texture.namespace && !texture.folder) {
            return null;
        }
        const link = texture.javaTextureLink();
        if (!link || link.charAt(0) === '#') {
            return null;
        }
        return link.indexOf(':') < 0 ? 'minecraft:' + link : link;
    }

    function compile() {
        const model = Codecs.java_block.compile({raw: true});
        const original = state.original || {};
        Object.keys(model).forEach(function (key) {
            if (key in original) {
                return;
            }
            const value = model[key];
            const empty = value && typeof value === 'object' && !Array.isArray(value) && Object.keys(value).length === 0;
            if (ADDED_KEYS.indexOf(key) >= 0 || empty) {
                delete model[key];
            }
        });
        return compileJSON(model, {indentation: '  '});
    }

    function markSaved() {
        try {
            Project.saved = true;
        } catch (e) {
            // Nothing to mark.
        }
    }

    // Reports the model if it changed and every texture painted since the last check.
    function check() {
        if (state.loading || !hasProject()) {
            return;
        }
        let text;
        try {
            text = compile();
        } catch (e) {
            return;
        }
        if (text !== state.last) {
            state.last = text;
            send({type: 'changed', text: text});
        }
        // Compared by image, not by Blockbench's saved flag: undoing a paint restores the image but not the flag.
        Texture.all.forEach(function (texture) {
            const source = texture.source;
            const target = location(texture);
            if (target && source && source !== state.images[texture.uuid] && !texture.error) {
                state.images[texture.uuid] = source;
                send({type: 'texture', location: target, png: texture.getBase64()});
            }
            texture.saved = true;
        });
        markSaved();
    }

    function preview() {
        return typeof Preview !== 'undefined' && Preview.selected && Preview.selected.camera
            && Preview.selected.controls ? Preview.selected : null;
    }

    async function open(message) {
        state.loading = true;
        try {
            let model = JSON.parse(message.text);
            if (!model || typeof model !== 'object' || Array.isArray(model)) {
                model = {};
            }
            // Keep the camera where it was while the same model reloads with the editor's edits.
            let view = preview();
            const camera = view && message.name === state.name && ModelProject.all.length
                ? {position: view.camera.position.clone(), target: view.controls.target.clone()} : null;
            while (ModelProject.all.length) {
                await ModelProject.all[0].close(true);
            }
            Codecs.java_block.load(model, {path: message.name, name: message.name});
            Project.name = message.name.replace(/\.json$/i, '');
            state.name = message.name;
            state.original = model;
            state.images = {};
            const textures = message.textures || {};
            Texture.all.forEach(function (texture) {
                const target = location(texture);
                if (target && textures[target]) {
                    texture.fromDataURL(textures[target]);
                }
            });
            // Let the images decode before marking everything as unchanged.
            await new Promise(function (resolve) {
                setTimeout(resolve, 50);
            });
            Texture.all.forEach(function (texture) {
                texture.saved = true;
                state.images[texture.uuid] = texture.source;
            });
            markSaved();
            view = preview();
            if (camera && view) {
                view.camera.position.copy(camera.position);
                view.controls.target.copy(camera.target);
                view.controls.update && view.controls.update();
            }
            state.last = compile();
            send({type: 'loaded', text: state.last});
        } catch (e) {
            send({type: 'error', text: String(e && e.message || e)});
        } finally {
            state.loading = false;
        }
    }

    let queue = Promise.resolve();

    window.__intellip = {
        open: function (message) {
            // Opens apply in order; a failed one must not block the next.
            queue = queue.then(function () {
                return open(message);
            }).catch(function () {});
        }
    };

    function install() {
        // The panel shows only the IDE's model: Blockbench's project tabs (and their New Tab button) are hidden.
        // !important beats the inline display Blockbench's Vue binding sets.
        const style = document.createElement('style');
        style.textContent = '#tab_bar { display: none !important; }';
        document.head.appendChild(style);
        if (typeof resizeWindow === 'function') {
            resizeWindow();
        }
        // Saving inside Blockbench saves the file in the IDE instead of downloading a copy.
        ['export_over', 'save_project', 'save_textures'].forEach(function (id) {
            const action = BarItems[id];
            if (action) {
                action.click = function () {
                    check();
                    send({type: 'save'});
                };
            }
        });
        ['finished_edit', 'undo', 'redo', 'edit_texture'].forEach(function (event) {
            try {
                Blockbench.on(event, function () {
                    setTimeout(check, 0);
                });
            } catch (e) {
                // An event this version does not have: the poll below still sees the change.
            }
        });
        setInterval(check, 1000);
        send({type: 'ready'});
    }

    const waiting = setInterval(function () {
        if (appReady()) {
            clearInterval(waiting);
            install();
        }
    }, 200);
})();
