# Layout
Web page loads centered on NYC or your current location
Pins mark the location of each station
Pins are color coded by inventory
When a pin is clicked on, a panel appears on the right
The panel contains sections for:
- Current inventory
- Top 5 destinations
- Average use by hour
When a pin is clicked on the map zooms to show the pin + the top 5 destination pins
- selected pin turns gold, destination pins turn blue
- stretch: directions appear to each pin
Toggleable heatmap overlay on map

# API Configuration
Set `VITE_CITIBIKE_API_BASE_URL` in the web app's environment to the API origin, for example `http://localhost:8080` for local development. Vite embeds this value at build time, so production deployments must provide the production API origin during the frontend build.

Mock API responses are disabled by default so local development uses the configured API. To use the MSW fixtures instead, set `VITE_ENABLE_MOCKS=true` in a local environment file. Restart the Vite dev server after changing either variable. If an older mock service worker is controlling the page, the app unregisters it and reloads once before using the live API.


# TODO Phase 2
Heatmap
Daily average use graph
Tab icon
Mobile view
Prod infra (secret, cloudFront, R53, domain)
