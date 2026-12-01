# CitiBike Web App

React and TypeScript map application for exploring Citi Bike stations and their top destinations.

## Requirements

- Node.js `20.19+` or `22.12+`
- npm
- A MapTiler API key for the map background

## Run locally

From this directory, install dependencies:

```sh
npm ci
```

Create a `.env.local` file in `citibike-web/`:

```dotenv
VITE_MAPTILER_API_KEY=your-maptiler-api-key
VITE_CITIBIKE_API_BASE_URL=https://your-dev-api-id.execute-api.us-east-1.amazonaws.com
```

Set `VITE_CITIBIKE_API_BASE_URL` to the **dev API's base URL** from the `ApiEndpointUrl` output of the `CitiBike-API-dev` CloudFormation stack. Use the origin only; the frontend adds `/api/v1/...` paths. The dev API allows local origins such as `http://localhost:5173`.

Mocks are disabled by default, so the app will call the dev API with this configuration. Start Vite:

```sh
npm run dev
```

Open the local URL printed by Vite, usually `http://localhost:5173`. Restart the Vite server after changing environment variables because Vite loads them when it starts.

## Use the API mock

The app includes Mock Service Worker (MSW) handlers for stations and top destinations. To use fixtures instead of the live API, create or update `.env.local`:

```dotenv
VITE_MAPTILER_API_KEY=your-maptiler-api-key
VITE_CITIBIKE_API_BASE_URL=https://api.example.com
VITE_ENABLE_MOCKS=true
```

With `VITE_ENABLE_MOCKS=true`, requests to the configured API base URL are intercepted and answered with mock data. The base URL can be any origin because the mock worker intercepts matching station routes. To return to the dev API, remove the `VITE_ENABLE_MOCKS` line or set it to `false`, then restart Vite. If a previously registered mock worker controls the page, the app unregisters it and reloads once.

Environment files are ignored by Git. Keep local keys and URLs in `.env.local` rather than committing them.

## Run the tests

Install dependencies first with `npm ci`, then run the full test suite once:

```sh
npm test -- --run
```

To run tests in watch mode while developing:

```sh
npm test
```

The suite uses Vitest, jsdom, and React Testing Library. Tests mock API calls and map components; they do not require AWS credentials or a deployed API.

## Other checks

```sh
npm run lint
npm run build
```

`npm run build` runs the TypeScript project build and creates the production frontend bundle in `dist/`.
