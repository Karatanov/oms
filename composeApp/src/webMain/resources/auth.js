// First-party, tab-scoped credentials: Safari blocks the API's cross-site cookie.
// Never put bearer tokens into download URLs, localStorage or external requests.
(() => {
    const key = 'oms.accessToken';
    let token = '';
    try { token = sessionStorage.getItem(key) || ''; } catch (_) { /* Memory-only fallback. */ }
    window.setOmsAccessToken = value => {
        token = value || '';
        try { if (token) sessionStorage.setItem(key, token); else sessionStorage.removeItem(key); } catch (_) {}
    };
    const apiUrl = value => {
        const base = new URL(omsApiUrl(''), location.href);
        const url = new URL(value, location.href);
        return url.origin === base.origin && url.pathname.startsWith(base.pathname + '/');
    };
    window.omsAuthorizationFor = url => apiUrl(url) && token ? 'Bearer ' + token : '';
    window.omsAuthenticatedFetch = (url, options = {}) => {
        const headers = new Headers(options.headers);
        const authorization = omsAuthorizationFor(url);
        if (authorization) headers.set('Authorization', authorization);
        return fetch(url, { ...options, headers, credentials: 'include' });
    };
    window.clearOmsAuthentication = () => {
        setOmsAccessToken('');
        // The local credential is cleared even if the server is unavailable.
        fetch(omsApiUrl('/auth/logout'), { method: 'POST', credentials: 'include' }).catch(() => {});
    };
    window.omsSetImageSource = async (image, url) => {
        const generation = (image.omsGeneration || 0) + 1;
        image.omsGeneration = generation;
        if (!omsAuthorizationFor(url)) { image.src = url; return; }
        try {
            const response = await omsAuthenticatedFetch(url);
            if (!response.ok) throw new Error('Image unavailable');
            const blob = await response.blob();
            if (image.omsGeneration !== generation) return;
            const objectUrl = URL.createObjectURL(blob);
            image.addEventListener('load', () => URL.revokeObjectURL(objectUrl), { once: true });
            image.addEventListener('error', () => URL.revokeObjectURL(objectUrl), { once: true });
            image.src = objectUrl;
        } catch (_) {
            if (image.omsGeneration === generation) image.dispatchEvent(new Event('error'));
        }
    };
    const downloadOmsResponse = async (url, options = {}) => {
        if (!apiUrl(url)) return;
        // Downloads bypass Ktor's request timeout. Bound both response headers
        // and body transfer; a stalled connection must not leave progress forever.
        const controller = new AbortController();
        let timedOut = false;
        const timeout = setTimeout(() => { timedOut = true; controller.abort(); }, 5 * 60 * 1000);
        const canShowProgress = typeof window.showOmsLoading === 'function';
        if (canShowProgress) window.showOmsLoading(
            typeof window.omsText === 'function' ? window.omsText('downloadingFile') : 'Preparing file…'
        );
        try {
            const response = await omsAuthenticatedFetch(url, { ...options, signal: controller.signal });
            if (!response.ok) {
                let message = '';
                try {
                    const payload = await response.json();
                    message = typeof payload?.message === 'string' ? payload.message : '';
                } catch (_) { /* A proxy may return an empty or non-JSON error body. */ }
                const authFailure = response.status === 401 || response.status === 403;
                const fallback = authFailure
                    ? (omsLanguage === 'en' ? 'Your session or permissions do not allow this download. Please sign in again.' : 'Ваша сесія або права доступу не дозволяють це завантаження. Увійдіть повторно.')
                    : (omsLanguage === 'en' ? 'Could not prepare the file. Please retry.' : 'Не вдалося підготувати файл. Повторіть спробу.');
                throw new Error(message || fallback);
            }
            const blobUrl = URL.createObjectURL(await response.blob());
            const disposition = response.headers.get('Content-Disposition') || '';
            const encoded = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
            const plain = /filename="?([^";]+)"?/i.exec(disposition);
            let filename = plain?.[1] || 'download';
            if (encoded) { try { filename = decodeURIComponent(encoded[1]); } catch (_) {} }
            const anchor = document.createElement('a');
            anchor.href = blobUrl; anchor.download = filename;
            document.body.append(anchor); anchor.click(); anchor.remove();
            setTimeout(() => URL.revokeObjectURL(blobUrl), 60000);
        } catch (error) {
            const fallback = omsLanguage === 'en' ? 'Could not download the file. Please retry.' : 'Не вдалося завантажити файл. Повторіть спробу.';
            const timeoutMessage = omsLanguage === 'en'
                ? 'The file download timed out. Please retry.'
                : 'Час очікування завантаження файлу вичерпано. Повторіть спробу.';
            alert(timedOut ? timeoutMessage : (error instanceof Error && error.message ? error.message : fallback));
        } finally {
            clearTimeout(timeout);
            if (canShowProgress) window.hideOmsLoading();
        }
    };
    window.openOmsDownload = url => downloadOmsResponse(url);
    window.openOmsInspectionPreview = async (reportUuid, openWorkbook) => {
        // Reserve the PDF tab in the original click gesture (Safari/pop-up
        // blockers do not allow window.open after an awaited API request).
        const viewer = window.open('about:blank', '_blank');
        if (viewer) {
            viewer.opener = null;
            try { viewer.sessionStorage.removeItem(key); } catch (_) {}
            viewer.document.title = omsLanguage === 'en' ? 'Inspection report' : 'Інспекційний звіт';
            viewer.document.body.textContent = omsLanguage === 'en' ? 'Opening report…' : 'Відкриваю звіт…';
        }
        const controller = new AbortController();
        const deadline = setTimeout(() => controller.abort(), 300000);
        const base = omsApiUrl('/inspection-reports/' + encodeURIComponent(reportUuid));
        try {
            const infoResponse = await omsAuthenticatedFetch(base + '/source-info', { signal: controller.signal });
            if (!infoResponse.ok) throw new Error('Report metadata unavailable');
            const info = await infoResponse.json();
            if (!/\.pdf$/i.test(info.fileName || '')) {
                if (viewer && !viewer.closed) viewer.close();
                openWorkbook();
                return;
            }
            if (viewer?.closed) return;
            const response = await omsAuthenticatedFetch(base + '/source-file', { signal: controller.signal });
            if (!response.ok) throw new Error('Original PDF unavailable');
            const body = await response.blob();
            if (!(await body.slice(0, 1024).text()).includes('%PDF-')) throw new Error('Invalid PDF response');
            if (viewer?.closed) return;
            // A bearer token cannot be put in a URL. Fetch the original bytes
            // with the existing auth headers, then let the browser PDF viewer
            // display a PDF-only Blob instead of following an attachment URL.
            const objectUrl = URL.createObjectURL(new Blob([body], { type: 'application/pdf' }));
            if (viewer) {
                viewer.location.replace(objectUrl);
                // Native PDF readers may request later pages long after opening.
                // Keep the Blob alive until its viewer is closed, not just 60s.
                const cleanup = setInterval(() => {
                    if (viewer.closed) { URL.revokeObjectURL(objectUrl); clearInterval(cleanup); }
                }, 1000);
            } else {
                // If a pop-up was blocked, still open the PDF in the current tab.
                window.location.assign(objectUrl);
            }
        } catch (_) {
            if (viewer && !viewer.closed) viewer.close();
            alert(omsLanguage === 'en'
                ? 'Could not open the report. Check your connection and permissions, then retry.'
                : 'Не вдалося відкрити звіт. Перевірте з’єднання та права доступу й повторіть спробу.');
        } finally { clearTimeout(deadline); }
    };
    window.openOmsJsonDownload = (url, jsonBody) => downloadOmsResponse(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: jsonBody
    });
})();
