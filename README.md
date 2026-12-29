# Kraken Common

![backend](https://img.shields.io/badge/backend-1f6feb)
![kraken](https://img.shields.io/badge/kraken-7c3aed)
![cardinal](https://img.shields.io/badge/cardinal-7c3aed)
![kotlin](https://img.shields.io/badge/kotlin-555555)
[![license](https://img.shields.io/github/license/icure/kraken-common)](LICENSE)

The shared code of the Kraken, the backend of the [Cardinal SDK](https://github.com/icure/cardinal-sdk). The cloud and open-source versions of the Kraken both use it.

> [!IMPORTANT]
> This repository is a Git submodule and does not build on its own. To run a Kraken on your own computer or server, use [Kraken Lite](https://github.com/icure/kraken-lite).

## Modules

| Module | What it contains |
|---|---|
| `domain` | The entities stored in the database, such as patients and contacts, and their filters |
| `dto` | The objects that the REST API receives and returns (v1 and v2) |
| `mapper` | The conversion between `domain` and `dto` |
| `dao` | The interfaces for database access, and the CouchDB views |
| `logic` | The interfaces for the business logic |
| `service` | The interfaces for the security layer between the API interface and the logic |
| `core` | The implementations of `dao` and `logic`, and the REST controllers |
| `jwt` | The creation and reading of authentication tokens |
| `utils` | Shared helper functions |

The versions of all shared dependencies are in `libs.versions.toml`.

## Used by

- [kraken-lite](https://github.com/icure/kraken-lite): the open-source version that you can install locally
- [kmehr-module](https://github.com/icure/kmehr-module): the module for Belgian KMEHR messages and SAM
- The cloud version of the Kraken (private)

## Development

You need Java 21. Work on this code from inside Kraken Lite:

```bash
git clone --recurse-submodules https://github.com/icure/kraken-lite.git
cd kraken-lite
./gradlew :lite-core:build
```

The shared code is in the `kraken-common` folder. To run the tests of one module:

```bash
./gradlew :kraken-common:domain:test
```

After a merge into `main`, a workflow opens pull requests to update the cloud version and `kmehr-module`. Update the submodule in `kraken-lite` separately.

## Help

- [Cardinal documentation](https://docs.icure.com/)
- [Discord community](https://discord.gg/eJzV864ahA)
- Bugs: [open an issue](https://github.com/icure/kraken-common/issues)
- Other questions: [contact@icure.com](mailto:contact@icure.com)

## License

[AGPL-3.0](LICENSE)
