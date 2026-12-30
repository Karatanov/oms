(() => {
    // Display-only links. The import target is independently enforced by Ktor.
    window.omsGoogleWorkbookUrl = target => {
        const defaults = { procurement: '1tN1kbjw94g3zHKLRNDjgryuBXbYWuk2j', payments: '1DDhqbcsF57uwQYwVAgG5kGZUvIr5_9yyCu2eFsvc5UI' };
        const id = window.omsReviewSources?.[target] || defaults[target];
        const tab = window.omsReviewSources ? '' : target === 'procurement'
            ? '?gid=1331483415#gid=1331483415' : '?gid=1819201782#gid=1819201782';
        return id && /^[A-Za-z0-9_-]{20,200}$/.test(id) ? `https://docs.google.com/spreadsheets/d/${id}/edit${tab}` : '';
    };
    let library;
    function loadPicker() {
        if (window.google?.picker) return Promise.resolve();
        if (library) return library;
        library = new Promise((resolve, reject) => {
            const script = document.createElement('script');
            const timer = setTimeout(() => finish(new Error('Google Picker could not be loaded.')), 20000);
            let settled = false;
            function finish(error) {
                if (settled) return;
                settled = true;
                clearTimeout(timer);
                script.onload = script.onerror = null;
                if (error) { script.remove(); reject(error); } else resolve();
            }
            script.src = 'https://apis.google.com/js/api.js';
            script.async = true;
            script.onerror = () => finish(new Error('Google Picker could not be loaded.'));
            script.onload = () => {
                if (settled) return;
                if (!window.gapi) { finish(new Error('Google Picker is unavailable.')); return; }
                window.gapi.load('picker', { callback: () => finish(), onerror: () => finish(new Error('Google Picker is unavailable.')) });
            };
            document.head.appendChild(script);
        }).catch(error => { library = null; throw error; });
        return library;
    }

    // No Google credential is persisted or sent through application URLs.
    // The server returns a token here only for a browser/user-bound drive.file
    // grant. Existing broad grants explicitly bypass Picker without disclosure.
    window.omsSelectGoogleWorkbook = async (ticket, english) => {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 30000);
        let config;
        try {
            const response = await omsAuthenticatedFetch(omsApiUrl('/auth/google/picker'), {
                method: 'POST', credentials: 'include', signal: controller.signal,
                headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ticket })
            });
            if (!response.ok) throw new Error(english ? 'Reconnect Google or upload XLSX manually.' : 'Підключіть Google повторно або завантажте XLSX вручну.');
            config = await response.json();
        } catch (_) {
            throw new Error(english ? 'Could not prepare Google file selection. Reconnect or upload XLSX manually.'
                : 'Не вдалося підготувати вибір файлу Google. Підключіться повторно або завантажте XLSX вручну.');
        } finally { clearTimeout(timer); }
        if (!config.required) return null;
        if (!config.accessToken || !config.apiKey || !config.appId || !config.fileId) {
            throw new Error(english ? 'Google Picker is not configured.' : 'Google Picker не налаштовано.');
        }
        try { await loadPicker(); }
        catch (_) { throw new Error(english ? 'Could not load Google Picker. Retry or upload XLSX manually.' : 'Не вдалося завантажити Google Picker. Повторіть спробу або завантажте XLSX вручну.'); }
        return new Promise((resolve, reject) => {
            let picker;
            let finished = false;
            const timer = setTimeout(() => finish(new Error(english ? 'Google file selection expired.' : 'Час вибору файлу Google минув.')), 600000);
            function finish(error, id) {
                if (finished) return;
                finished = true;
                clearTimeout(timer);
                config.accessToken = null;
                try { picker?.setVisible(false); picker?.dispose?.(); } catch (_) { /* Still settle cancellation/retry. */ }
                if (error) reject(error); else resolve(id);
            }
            try {
                const view = new google.picker.View(google.picker.ViewId.DOCS);
                view.setMimeTypes('application/vnd.google-apps.spreadsheet,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-excel');
                picker = new google.picker.PickerBuilder()
                    .setDeveloperKey(config.apiKey).setAppId(config.appId).setOAuthToken(config.accessToken)
                    .setTitle(english ? 'Select the approved workbook' : 'Виберіть затверджену книгу')
                    .setLocale(english ? 'en' : 'uk').addView(view)
                    .setCallback(data => {
                        if (data.action === google.picker.Action.CANCEL) {
                            finish(new Error(english ? 'Google file selection cancelled.' : 'Вибір файлу Google скасовано.'));
                        } else if (data.action === google.picker.Action.PICKED) {
                            const id = data[google.picker.Response.DOCUMENTS]?.[0]?.[google.picker.Document.ID];
                            if (id !== config.fileId) {
                                finish(new Error(english ? 'Select the approved workbook linked in the update dialog.' : 'Виберіть затверджену книгу за посиланням у вікні оновлення.'));
                            } else finish(null, id);
                        }
                    }).build();
                picker.setVisible(true);
            } catch (_) { finish(new Error(english ? 'Could not open Google Picker.' : 'Не вдалося відкрити Google Picker.')); }
        });
    };
})();
