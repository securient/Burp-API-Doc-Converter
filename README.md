# API Doc Converter - Burp Suite Extension

**Turn any web application into a documented API.**

API Doc Converter is a Burp Suite extension that passively records in-scope HTTP traffic and generates API specifications from observed requests and responses. It works with any web application -- even those with no API documentation, no OpenAPI spec, or ones that only make traditional HTML form-based HTTP calls.

## Why This Exists

There are many web applications where:

- Access to the underlying API requires an admin-issued API key you don't have
- The API exists but has no public documentation
- The application uses standard HTTP CRUD calls and has no formal API at all

If you're a pentester running an authorized assessment, or a developer building agentic workflows against such applications, you need a machine-readable API spec. This extension generates one by simply watching you browse the application through Burp Suite's proxy.

The generated OpenAPI/Postman/GraphQL specs can then be fed directly into automation tools, LLM-based agents, or manual testing workflows.

## Features

### Traffic Recording
- **Manual recording control** -- Start, Pause, Resume, and Stop recording via toolbar buttons. Recording never starts automatically.
- **Scope-aware** -- Only captures traffic for targets in Burp's suite-wide scope.
- **Scope change monitoring** -- If a target host is removed from scope while recording, the extension automatically pauses and shows a warning dialog explaining which host was removed.
- **Static asset filtering** -- Automatically ignores JS, CSS, images, fonts, source maps, and other non-API traffic.
- **Non-blocking architecture** -- All analysis runs on a background thread pool. The extension never blocks Burp's HTTP proxy pipeline, even under heavy traffic.

### Per-Host Data Isolation
- **Host column** -- Every captured endpoint displays its host, so traffic from multiple domains is clearly separated.
- **Host filter dropdown** -- Filter the endpoint table by host. Select "All Hosts" to see everything, or pick a specific host to focus on its API.
- **Per-host export** -- When a host is selected in the filter, the export only includes that host's endpoints and base URLs. This is essential when your scope uses a regex that matches many subdomains and you need a spec for just one.
- **Scope change separation** -- When you unscope one domain and add a different one, the new domain's traffic is captured into its own set of endpoints. The old domain's data is preserved but no longer receives new traffic. Switch between them at any time via the host dropdown.

### Analysis Engine
- **Path parameterization** -- Automatically detects dynamic URL segments and collapses them into templates:
  - Numeric IDs: `/users/123` becomes `/users/{id}`
  - UUIDs: `/items/550e8400-e29b-...` becomes `/items/{uuid}`
  - MongoDB ObjectIds: `/docs/507f1f77bcf86cd799439011` becomes `/docs/{objectId}`
  - Long tokens: `/verify/eyJhbGciOiJIUzI1NiJ9...` becomes `/verify/{token}`
  - Custom overrides via the Path Parameters dialog
- **Schema inference** -- Infers JSON Schema from request/response bodies with type detection (`string`, `integer`, `number`, `boolean`, `object`, `array`) and format detection (`email`, `date-time`, `uuid`, `uri`, `ipv4`, `int32`, `int64`).
- **Schema merging** -- Multiple observations of the same endpoint are merged: union of all properties, fields present in every observation marked as `required`, type widening on conflicts, and enum detection for fields with few distinct values.
- **Authentication detection** -- Identifies six auth schemes per endpoint:
  - Cookie-based sessions
  - Bearer tokens (`Authorization: Bearer ...`)
  - Basic auth (`Authorization: Basic ...`)
  - API keys in headers (`X-API-Key`, `X-Auth-Token`, etc.)
  - API keys in query parameters (`api_key`, `access_token`, etc.)
  - CSRF tokens (`X-CSRF-Token`, `X-XSRF-Token`)
- **Content-Type tracking** -- Records both request and response content types per endpoint.

### GraphQL Support
- **Automatic detection** -- Identifies GraphQL endpoints by path (`/graphql`, `/api/graphql`, `/gql`, etc.) and by request body structure (JSON with a `query` field containing GraphQL syntax).
- **Operation parsing** -- Extracts operation type (`query`, `mutation`, `subscription`), operation name, and variable definitions using regex-based parsing.
- **Variable type inference** -- Infers types from both the GraphQL query string annotations (`$id: ID!`) and the JSON `variables` object.
- **Response schema capture** -- Infers response schemas from the `data` field in GraphQL responses.

### Pentest Automation Features
- **cURL command generation** -- Select any endpoint to get a ready-to-use `curl` command with the correct method, URL, auth headers (as placeholders), and request body. One-click "Copy to Clipboard" button for fast testing.
- **Sensitive data flagging** -- Automatically scans request and response schemas for 30+ sensitive field patterns (passwords, tokens, API keys, credit card numbers, SSNs, PII). Reports findings with OWASP-aligned recommendations for API3:2023 (Excessive Data Exposure).

### Export Formats
- **OpenAPI 3.0.3 (JSON)** -- Complete spec with servers, paths, parameters, request bodies, response schemas, security schemes, tags, and sanitized examples.
- **OpenAPI 3.0.3 (YAML)** -- Same content as JSON, serialized with a lightweight built-in YAML writer (no external dependency).
- **Postman Collection v2.1** -- Ready-to-import collection with folder grouping, path variables, query params, auth config, request bodies, and collection-level variables.
- **GraphQL Schema (SDL)** -- Schema Definition Language document with `Query`, `Mutation`, and `Subscription` types, argument definitions, and response type definitions inferred from observed operations.

### UI
- **Live endpoint table** -- Auto-refreshing, sortable table showing Host, Method, Path Template, Auth, Hits, Content Types, and GraphQL flag.
- **Detail panel** with seven tabs:
  - **Request Schema** -- Inferred JSON schema for request bodies
  - **Response Schema** -- Inferred schemas grouped by HTTP status code
  - **Parameters** -- Path, query, and header parameters with types, formats, and examples
  - **Auth** -- Detected authentication schemes with header/param names
  - **GraphQL** -- Operation details, variables, response schemas, and raw queries
  - **cURL** -- Generated cURL command with copy button
  - **Sensitive Data** -- Automated sensitive field analysis with recommendations
- **Path parameter editor** -- Dialog for adding custom path prefix to template overrides.

## Requirements

- **Burp Suite** Professional or Community Edition (2023.1 or later)
- **Java 17+** for building from source (Burp Suite bundles its own JRE at runtime)

## Building from Source

### Prerequisites

You need Java 17+ installed. If you don't have it:

```bash
# macOS (Homebrew)
brew install openjdk@17
echo 'export PATH="/opt/homebrew/opt/openjdk@17/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc

# Ubuntu/Debian
sudo apt install openjdk-17-jdk

# Verify
java -version
```

### Build

```bash
# Clone the repository
git clone https://github.com/securient/Burp-API-Doc-Converter.git
cd Burp-API-Doc-Converter

# Build the fat JAR (includes all dependencies)
./gradlew shadowJar

# The output JAR is at:
#   build/libs/api-doc-converter-1.0.0.jar
```

The `shadowJar` task produces a single fat JAR (~420KB) with Gson bundled and relocated to avoid classpath conflicts with Burp Suite's internal libraries.

If you just want a quick build without the shadow relocation:

```bash
./gradlew build
```

### Project Structure

```
api-doc-converter/
  build.gradle                          # Gradle build config (shadow plugin, Montoya API, Gson)
  settings.gradle
  src/main/java/com/apidocconverter/
    ApiDocConverterExtension.java        # BurpExtension entry point
    model/
      EndpointData.java                  # Core endpoint data model (per-host keyed)
      ParameterData.java                 # Parameter with inferred type
      SchemaNode.java                    # Recursive JSON Schema tree
      AuthInfo.java                      # Auth scheme detection results
      GraphQLOperationData.java          # GraphQL operation info
      RecordingState.java                # Enum: STOPPED, RECORDING, PAUSED
    recorder/
      TrafficRecorder.java               # Orchestrates recording + per-host filtering
      TrafficHttpHandler.java            # Montoya HttpHandler implementation
      ScopeChangeMonitor.java            # Montoya ScopeChangeHandler implementation
      StaticAssetFilter.java             # Filters static assets by path/content-type
    analyzer/
      SchemaInferrer.java                # JSON/form/value schema inference
      SchemaMerger.java                  # Cross-observation schema merging
      PathParameterizer.java             # Heuristic path parameter detection
      AuthDetector.java                  # Auth scheme detection from headers/params
      ContentTypeAnalyzer.java           # MIME type parsing and categorization
      GraphQLAnalyzer.java               # GraphQL detection + operation parsing
    exporter/
      OpenAPIExporter.java               # OpenAPI 3.0.3 JSON/YAML generator
      PostmanExporter.java               # Postman Collection v2.1 generator
      GraphQLSchemaExporter.java         # GraphQL SDL generator
      YamlWriter.java                    # Lightweight Map-to-YAML serializer
    ui/
      MainTab.java                       # Top-level extension tab with host filtering
      ToolbarPanel.java                  # Recording controls, host dropdown, export
      EndpointTableModel.java            # JTable model with Host column
      EndpointDetailPanel.java           # 7-tab detail view (schema, cURL, sensitive data)
      ExportDialog.java                  # File save dialog per format
      PathParameterDialog.java           # Path template override editor
```

## Installation in Burp Suite

1. Build the JAR (see above), or download from Releases
2. Open Burp Suite
3. Go to **Extensions** > **Installed** > **Add**
4. Set **Extension type** to **Java**
5. Select the `api-doc-converter-*.jar` file
6. Click **Next**

The extension loads and creates an **API Doc Converter** tab in Burp Suite's top-level tab bar.

## Usage

### Step 1: Add Targets to Scope

Go to **Target** > **Scope** and add your target URLs. You can use exact URLs or regex patterns (e.g., `.*\.example\.com` to match all subdomains).

### Step 2: Start Recording

Navigate to the **API Doc Converter** tab and click **Start Recording**. The status indicator turns green with "Recording...".

### Step 3: Browse the Target Application

Use Burp's embedded browser or your own browser configured to proxy through Burp. Browse the application normally:

- Log in
- Navigate through pages
- Submit forms
- Trigger AJAX/API calls
- Use all features you want documented

The endpoint table populates in real-time. Each row shows the host, HTTP method, parameterized path template, detected auth type, hit count, and content types.

### Step 4: Filter by Host

If you have multiple domains in scope, use the **Host** dropdown to focus on one. This filters both the table and the export.

### Step 5: Review Captured Data

Click any endpoint row to inspect it in the detail panel:

- **Request Schema** tab shows the inferred JSON schema for request bodies
- **Response Schema** tab shows schemas per HTTP status code
- **Parameters** tab lists path, query, and header params with types and examples
- **cURL** tab shows a ready-to-use curl command (click "Copy cURL to Clipboard")
- **Sensitive Data** tab flags fields that may contain passwords, tokens, or PII

### Step 6: Export

1. Select a host from the dropdown (or "All Hosts")
2. Choose the export format (OpenAPI JSON, OpenAPI YAML, Postman, or GraphQL SDL)
3. Click **Export**
4. Choose a file location

The generated spec is ready to use with tools like Swagger UI, Postman, Insomnia, or as input to LLM-based agentic workflows.

## Use Cases

- **Authorized penetration testing** -- Generate an API spec for a target application that has no documentation, then feed it into automated scanning tools or custom scripts.
- **Agentic AI workflows** -- Give an LLM agent a structured API spec for a web application so it can make targeted API calls without needing pre-existing documentation.
- **API discovery** -- Understand what APIs a web application actually uses under the hood, including internal/undocumented endpoints.
- **Security auditing** -- Use the sensitive data flagging to identify endpoints that handle credentials, tokens, or PII, and the cURL generator for quick manual verification.
- **Reverse engineering** -- Document a third-party application's API surface by observing its HTTP traffic.

## Contributing

We welcome contributions! See [CONTRIBUTING.md](CONTRIBUTING.md) for guidelines.

- **Report a bug** -- [Open a bug report](https://github.com/securient/Burp-API-Doc-Converter/issues/new?labels=bug&template=bug_report.md)
- **Request a feature** -- [Open a feature request](https://github.com/securient/Burp-API-Doc-Converter/issues/new?labels=enhancement&template=feature_request.md)
- **Submit a PR** -- Fork the repo, create a branch, and open a pull request against `main`

### Areas Where Help is Appreciated

- Additional export formats (HAR, RAML, API Blueprint)
- WebSocket traffic capture and documentation
- XML request/response schema inference
- Improved GraphQL introspection support
- Unit tests
- UI/UX improvements

## Authors

- [@securient](https://github.com/securient)
- [@anirudhduggal](https://github.com/anirudhduggal)

## License

MIT License -- see [LICENSE](LICENSE) for details.
