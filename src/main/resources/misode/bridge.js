// Injected into misode (misode.github.io) by intelliP's MisodePanel after each page load.
// misode keeps the open JSON in its output panel (an Ace editor, or a plain textarea with highlighting off). Pasting
// into that panel and leaving it is misode's own import, so the IDE sends text the same way, and polls the panel to
// see misode's edits. Messages go to Java through JCEF's window.cefQuery.
//
// Before the page reports ready, the project's packs are mirrored into a misode project: misode keeps a project's files
// in its IndexedDB (database misode-spyglass-fs, store files, one {uri, type, content} entry per file below the
// project's root URI) and its project list in localStorage. Each entry the IDE writes carries an intellipStamp, so only
// files that changed on disk are sent again. misode reads that storage when it starts, so new files, removed files and a
// new project need a reload.
(function (theme, mirrorRoot) {
    // misode reads its theme on start, so matching the IDE's theme reloads the page once.
    try {
        if (localStorage.getItem('theme') !== theme) {
            localStorage.setItem('theme', theme);
            location.reload();
            return;
        }
    } catch (e) {
        // No storage: keep misode's own theme.
    }
    if (window.__intellip) {
        return;
    }

    function send(type, text) {
        window.cefQuery({
            request: JSON.stringify({type: type, text: text}),
            persistent: false,
            onSuccess: function () {},
            onFailure: function () {}
        });
    }

    function ace() {
        const element = document.getElementById('editor');
        return element && element.env && element.env.editor;
    }

    function textarea() {
        return document.querySelector('textarea.source');
    }

    function read() {
        const editor = ace();
        if (editor) {
            return editor.getSession().getValue();
        }
        const area = textarea();
        return area ? area.value : null;
    }

    // The IDE's editor is the output: hide misode's own output panel and its buttons.
    const style = document.createElement('style');
    style.textContent = '.popup-source, .action-code, .action-copy, .action-download { display: none !important; }';
    document.head.appendChild(style);

    const initialPath = location.pathname;
    let last = null;
    let readyPath = null;
    // The page reports ready only once the mirror is applied (at once without a project).
    let mirrorDone = !mirrorRoot;

    const DB_NAME = 'misode-spyglass-fs';
    const STORE = 'files';
    const PROJECTS = 'misode_projects';
    const OPEN_PROJECT = 'misode_open_project';
    const DRAFTS = {name: 'Drafts', namespace: 'draft', storage: {type: 'indexeddb', rootUri: 'file:///root/drafts/'}};

    function openDb() {
        return new Promise(function (resolve, reject) {
            // Same schema as misode's own, in case the IDE gets there first.
            const request = indexedDB.open(DB_NAME, 1);
            request.onupgradeneeded = function () {
                request.result.createObjectStore(STORE, {keyPath: 'uri'});
            };
            request.onsuccess = function () {
                resolve(request.result);
            };
            request.onerror = function () {
                reject(request.error);
            };
        });
    }

    // Reports {path: stamp} of the files below the mirror root; null for files misode wrote itself.
    function reportMirror() {
        openDb().then(function (db) {
            const stamps = {};
            const store = db.transaction(STORE, 'readonly').objectStore(STORE);
            const request = store.openCursor(IDBKeyRange.bound(mirrorRoot, mirrorRoot + '\uffff'));
            request.onsuccess = function () {
                const cursor = request.result;
                if (!cursor) {
                    send('mirror', JSON.stringify(stamps));
                    return;
                }
                const entry = cursor.value;
                if (entry.type === 'file') {
                    stamps[entry.uri.substring(mirrorRoot.length)] = entry.intellipStamp || null;
                }
                cursor.continue();
            };
            request.onerror = function () {
                send('mirror', '{}');
            };
        }, function () {
            mirrorDone = true;
        });
    }

    // Registers and opens the project in misode's list; true when the list changed (misode reads it on start).
    function registerProject(project) {
        let projects;
        try {
            projects = JSON.parse(localStorage.getItem(PROJECTS));
        } catch (e) {
            projects = null;
        }
        if (!Array.isArray(projects)) {
            projects = [DRAFTS];
        }
        const mine = projects.filter(function (p) {
            return p.storage && p.storage.rootUri === project.rootUri;
        })[0];
        function taken(name) {
            return projects.some(function (p) {
                return p !== mine && p.name.trim().toLowerCase() === name.trim().toLowerCase();
            });
        }
        let name = project.name;
        for (let i = 2; taken(name); i++) {
            name = project.name + ' (intelliP' + (i > 2 ? ' ' + (i - 1) : '') + ')';
        }
        const entry = {name: name, storage: {type: 'indexeddb', rootUri: project.rootUri}};
        if (project.namespace) {
            entry.namespace = project.namespace;
        }
        // misode updates the version when the user switches it; only new projects get the IDE's.
        const version = mine && mine.version ? mine.version : project.version;
        if (version) {
            entry.version = version;
        }
        let changed = !mine || mine.name !== entry.name || (mine.namespace || null) !== (entry.namespace || null);
        if (changed) {
            projects = mine
                ? projects.map(function (p) { return p === mine ? entry : p; })
                : projects.concat([entry]);
            localStorage.setItem(PROJECTS, JSON.stringify(projects));
        }
        if (localStorage.getItem(OPEN_PROJECT) !== name) {
            localStorage.setItem(OPEN_PROJECT, name);
            changed = true;
        }
        return changed;
    }

    const MINE = 'file:///root/projects/intellip-';

    // Removes every intelliP project except the one at keepRoot (none when null) from misode's list and its files from
    // IndexedDB, so folders opened earlier leave nothing behind. Resolves true when the list changed (misode reads it
    // on start).
    function cleanup(keepRoot) {
        let changed = false;
        try {
            const projects = JSON.parse(localStorage.getItem(PROJECTS));
            if (Array.isArray(projects)) {
                const stale = projects.filter(function (p) {
                    const uri = p.storage && p.storage.rootUri;
                    return typeof uri === 'string' && uri.indexOf(MINE) === 0 && uri !== keepRoot;
                });
                if (stale.length) {
                    localStorage.setItem(PROJECTS, JSON.stringify(projects.filter(function (p) {
                        return stale.indexOf(p) < 0;
                    })));
                    if (stale.some(function (p) { return p.name === localStorage.getItem(OPEN_PROJECT); })) {
                        localStorage.setItem(OPEN_PROJECT, DRAFTS.name);
                    }
                    changed = true;
                }
            }
        } catch (e) {
            return Promise.resolve(false);
        }
        return openDb().then(function (db) {
            return new Promise(function (resolve) {
                const transaction = db.transaction(STORE, 'readwrite');
                const request = transaction.objectStore(STORE).openCursor(IDBKeyRange.bound(MINE, MINE + '￿'));
                request.onsuccess = function () {
                    const cursor = request.result;
                    if (!cursor) {
                        return;
                    }
                    if (!keepRoot || cursor.value.uri.indexOf(keepRoot) !== 0) {
                        cursor.delete();
                    }
                    cursor.continue();
                };
                transaction.oncomplete = function () {
                    resolve(changed);
                };
                transaction.onerror = function () {
                    resolve(changed);
                };
            });
        }, function () {
            return changed;
        });
    }

    let applying = Promise.resolve();

    function applyMirror(message) {
        return openDb().then(function (db) {
            return new Promise(function (resolve, reject) {
                const transaction = db.transaction(STORE, 'readwrite');
                const store = transaction.objectStore(STORE);
                const encoder = new TextEncoder();
                if (mirrorRoot && (message.writes.length || message.deletes.length)) {
                    store.put({uri: mirrorRoot, type: 'directory'});
                }
                message.writes.forEach(function (write) {
                    store.put({
                        uri: mirrorRoot + write.path,
                        type: 'file',
                        content: encoder.encode(write.text),
                        intellipStamp: write.stamp
                    });
                });
                message.deletes.forEach(function (path) {
                    store.delete(mirrorRoot + path);
                });
                transaction.oncomplete = function () {
                    resolve();
                };
                transaction.onerror = function () {
                    reject(transaction.error);
                };
            });
        }).then(function () {
            if (!message.last) {
                return;
            }
            return cleanup(message.project ? mirrorRoot : null).then(function (removed) {
                let changed;
                try {
                    changed = message.project ? registerProject(message.project) : false;
                } catch (e) {
                    changed = false;
                }
                if (message.reload || changed || removed) {
                    location.reload();
                    return;
                }
                mirrorDone = true;
            });
        });
    }

    window.__intellip = {
        setText: function (text) {
            const editor = ace();
            if (editor) {
                editor.getSession().setValue(text);
                last = editor.getSession().getValue();
                editor._signal('blur', {});
                return;
            }
            const area = textarea();
            if (area) {
                area.value = text;
                last = text;
                area.dispatchEvent(new FocusEvent('blur'));
            }
        },
        mirror: function (message) {
            // Batches apply in order; a failed batch must not block the page.
            applying = applying.then(function () {
                return applyMirror(message);
            }).catch(function () {
                if (message.last) {
                    mirrorDone = true;
                }
            });
        },
        setTheme: function (next) {
            if (localStorage.getItem('theme') !== next) {
                localStorage.setItem('theme', next);
                location.reload();
            }
        }
    };

    setInterval(function () {
        if (readyPath !== null && location.pathname !== readyPath) {
            // The user opened another generator inside misode: its JSON is not this file's.
            readyPath = null;
            last = null;
            send('left', location.href);
            return;
        }
        const value = read();
        if (value === null || value === '') {
            return;
        }
        if (readyPath === null && !mirrorDone) {
            return;
        }
        if (readyPath === null) {
            if (last === null && location.pathname === initialPath) {
                readyPath = location.pathname;
                last = value;
                send('ready', value);
            }
            return;
        }
        if (value !== last) {
            last = value;
            send('changed', value);
        }
    }, 150);

    if (mirrorRoot) {
        reportMirror();
        // Never keep the page waiting for an answer that does not come.
        setTimeout(function () {
            mirrorDone = true;
        }, 60000);
    } else {
        // No mirror (no folder, or mirroring switched off): drop what earlier folders left behind.
        cleanup(null).then(function (removed) {
            if (removed) {
                location.reload();
            }
        });
    }

})('%THEME%', '%MIRROR_ROOT%');
