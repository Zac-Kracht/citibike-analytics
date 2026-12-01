import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'
import 'maplibre-gl/dist/maplibre-gl.css';

async function enableMocking(): Promise<boolean> {
    if (import.meta.env.MODE !== 'development') {
        return true;
    }

    if (import.meta.env.VITE_ENABLE_MOCKS === 'true') {
        const { worker } = await import('./mocks/browser');
        await worker.start();
        return true;
    }

    if ('serviceWorker' in navigator) {
        const registrations = await navigator.serviceWorker.getRegistrations();
        const mockRegistrations = registrations.filter(registration =>
            [registration.active, registration.installing, registration.waiting]
                .some(serviceWorker => serviceWorker?.scriptURL.endsWith('/mockServiceWorker.js'))
        );

        if (mockRegistrations.length > 0) {
            await Promise.all(mockRegistrations.map(registration => registration.unregister()));

            // An already-controlled page remains controlled until it reloads.
            if (navigator.serviceWorker.controller) {
                window.location.reload();
                return false;
            }
        }
    }

    return true;
}


enableMocking().then(shouldRender => {
    if (!shouldRender) return;

    createRoot(document.getElementById('root')!).render(
        <App />
    );
});
