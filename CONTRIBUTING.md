# Contributing to API Doc Converter

Thank you for your interest in contributing! This project is open source and we welcome contributions of all kinds.

## How to Contribute

### Reporting Bugs

If you find a bug, please [open an issue](https://github.com/securient/Burp-API-Doc-Converter/issues/new?labels=bug&template=bug_report.md) with:

- A clear description of the problem
- Steps to reproduce the issue
- Expected vs actual behavior
- Burp Suite version and OS
- Any relevant error messages from Burp's extension output tab

### Requesting Features

Have an idea for a new feature? [Open a feature request](https://github.com/securient/Burp-API-Doc-Converter/issues/new?labels=enhancement&template=feature_request.md) with:

- A description of the feature and why it would be useful
- Any examples or mockups if applicable
- Your use case (pentesting, automation, API discovery, etc.)

### Submitting Code Changes

1. **Fork** the repository
2. **Create a branch** from `main` for your change:
   ```bash
   git checkout -b feature/your-feature-name
   ```
3. **Make your changes** and ensure the project builds:
   ```bash
   ./gradlew clean build
   ```
4. **Commit** with a clear message describing what and why:
   ```bash
   git commit -m "Add support for XML request body schema inference"
   ```
5. **Push** to your fork and open a **Pull Request** against `main`
6. A code owner will review your PR

### Development Setup

1. Clone the repo:
   ```bash
   git clone https://github.com/securient/Burp-API-Doc-Converter.git
   cd Burp-API-Doc-Converter
   ```
2. Install Java 17+:
   ```bash
   # macOS
   brew install openjdk@17
   # Ubuntu/Debian
   sudo apt install openjdk-17-jdk
   ```
3. Build:
   ```bash
   ./gradlew shadowJar
   ```
4. Load `build/libs/api-doc-converter-1.0.0.jar` into Burp Suite for testing.

### Code Guidelines

- Follow existing code style and naming conventions
- Keep changes focused -- one feature or fix per PR
- Add comments for non-obvious logic
- Performance matters -- the extension runs inside Burp Suite's JVM. Avoid blocking Burp's HTTP processing thread. All heavy work should go through the background worker pool in `TrafficRecorder`.

### Areas Where Help is Appreciated

- Additional export formats (e.g., HAR, RAML, API Blueprint)
- WebSocket traffic capture and documentation
- XML request/response schema inference
- Improved GraphQL introspection support
- Unit tests
- UI/UX improvements

## Code of Conduct

Be respectful and constructive. We're all here to build useful security tools.
