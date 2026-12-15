# Spring Cloud Stream Binder for Solace

## Overview

A Spring Cloud Stream Binder for Solace

## Table of contents

- [Spring Cloud Stream Binder for Solace](#spring-cloud-stream-binder-for-solace)
    - [Overview](#overview)
    - [Table of contents](#table-of-contents)
    - [Spring Cloud Version Compatibility](#spring-cloud-version-compatibility)
    - [Fork vs Original](#fork-vs-original)
    - [Using it with Maven](#using-it-with-maven)
    - [Documentation](#documentation)
    - [Local Development](#local-development)
    - [Contributing](#contributing)
    - [Authors](#authors)
    - [License](#license)
    - [Code of Conduct](#code-of-conduct)
    - [Support](#support)
    - [Links](#links)

---

## Spring Cloud Version Compatibility

Consult the table below to determine which version of the BOM you need to use:

| Spring Cloud | Spring Cloud Stream Binder Solace | Spring Boot | sol-jcsmp |
|--------------|-----------------------------------|-------------|-----------|
| 2026.0.0     | 10.3.1                            | 4.2.0       | 10.30.2   |
| 2026.0.0     | 10.3.0                            | 4.2.0       | 10.30.2   |
| 2026.0.0     | 10.2.0                            | 4.2.0       | 10.30.2   |
| 2025.1.4     | 10.1.0                            | 4.1.2       | 10.30.2   |
| 2025.1.4     | 10.0.0                            | 4.1.2       | 10.30.2   |
| 2025.1.4     | 9.6.1                             | 4.1.2       | 10.30.2   |
| 2025.1.3     | 9.6.0                             | 4.1.1       | 10.30.2   |
| 2025.1.3     | 9.5.2                             | 4.1.1       | 10.30.2   |
| 2025.1.3     | 9.5.0                             | 4.1.1       | 10.30.1   |
| 2025.1.3     | 9.4.0                             | 4.1.1       | 10.30.1   |
| 2025.1.3     | 9.3.1                             | 4.1.1       | 10.30.1   |
| 2025.1.2     | 9.3.0                             | 4.1.0       | 10.30.1   |
| 2025.1.2     | 9.2.0                             | 4.1.0       | 10.30.1   |
| 2025.1.2     | 9.1.0                             | 4.1.0       | 10.30.1   |
| 2025.1.1     | 9.0.2                             | 4.0.4       | 10.29.0   |
| 2025.1.1     | 9.0.1                             | 4.0.4       | 10.29.0   |
| 2025.1.1     | 9.0.0                             | 4.0.4       | 10.29.0   |
| 2025.1.1     | 8.0.0                             | 4.0.2       | 10.29.0   |
| 2025.0.0     | 7.4.5                             | 3.5.8       | 10.29.0   |
| 2025.0.0     | 7.4.4                             | 3.5.8       | 10.29.0   |
| 2025.0.0     | 7.4.3                             | 3.5.8       | 10.29.0   |
| 2025.0.0     | 7.4.2                             | 3.5.8       | 10.29.0   |
| 2025.0.0     | 7.4.0                             | 3.5.5       | 10.28.1   |
| 2025.0.0     | 7.3.0                             | 3.5.5       | 10.28.1   |
| 2025.0.0     | 7.2.2                             | 3.5.5       | 10.28.1   |
| 2025.0.0     | 7.2.1                             | 3.5.5       | 10.28.1   |
| 2025.0.0     | 7.2.0                             | 3.5.5       | 10.28.1   |
| 2025.0.0     | 7.1.0                             | 3.5.5       | 10.28.1   |
| 2025.0.0     | 7.0.3                             | 3.5.4       | 10.27.3   |
| 2025.0.0     | 7.0.2                             | 3.5.4       | 10.27.3   |
| 2025.0.0     | 7.0.1                             | 3.5.4       | 10.27.3   |
| 2025.0.0     | 7.0.0                             | 3.5.3       | 10.27.2   |
| 2025.0.0     | 6.0.1                             | 3.5.3       | 10.27.2   |
| 2025.0.0     | 6.0.0                             | 3.5.3       | 10.27.2   |
| 2024.0.1     | 5.2.0                             | 3.4.4       | 10.28.1   |
| 2024.0.1     | 5.1.1                             | 3.4.4       | 10.28.1   |
| 2024.0.1     | 5.1.0                             | 3.4.4       | 10.28.1   |
| 2024.0.1     | 5.0.11                            | 3.4.4       | 10.27.1   |
| 2024.0.1     | 5.0.10                            | 3.4.4       | 10.27.1   |
| 2024.0.1     | 5.0.8                             | 3.4.4       | 10.26.0   |
| 2024.0.1     | 5.0.7                             | 3.4.3       | 10.25.2   |
| 2024.0.0     | 5.0.6                             | 3.4.2       | 10.25.2   |
| 2024.0.0     | 5.0.5                             | 3.4.2       | 10.25.2   |
| 2023.0.3     | 5.0.4                             | 3.3.5       | 10.25.1   |
| 2023.0.3     | 5.0.2                             | 3.3.3       | 10.24.1   |
| 2023.0.3     | 5.0.1                             | 3.3.3       | 10.24.1   |
| 2023.0.3     | 5.0.0                             | 3.3.2       | 10.24.1   |
| 2023.0.3     | 4.2.4                             | 3.3.2       | 10.24.1   |
| 2023.0.3     | 4.2.3                             | 3.3.2       | 10.24.1   |
| 2023.0.2     | 4.2.2                             | 3.3.1       | 10.24.0   |
| 2023.0.2     | 4.2.1                             | 3.3.1       | 10.23.0   |
| 2023.0.2     | 4.2.0                             | 3.3.0       | 10.23.0   |
| 2023.0.1     | 4.0.1                             | 3.2.5       | 10.23.0   |
| 2023.0.1     | 4.0.0                             | 3.2.5       | 10.23.0   |

For older versions you can try at your own risk or use the original version from solace:
https://github.com/SolaceDev/solace-spring-cloud

## Fork vs Original

Check out the difference between this fork and the original solace spring cloud stream binder
[COMPARE_WITH_SOLACE.md](COMPARE_WITH_SOLACE.md)

## Using it with Maven

```xml

<dependencies>
    <dependency>
        <groupId>ch.sbb</groupId>
        <artifactId>spring-cloud-stream-binder-solace</artifactId>
        <version>10.3.1</version>
    </dependency>
</dependencies>
```

## Documentation

*   **[API Documentation](API.md)**: Detailed description of properties, configuration options, and API usage.
*   **[Migration Guide](MIGRATION.md)**: Steps for upgrading between major versions.
*   **[Changelog](CHANGELOG.md)**: List of all notable changes for each release.

## Local Development

To speed up local build time when running integration tests, you can adjust the `failsafe.forkCount` parameter to run tests concurrently across multiple JVM forks. For example, to run 4 forks per CPU core:
```shell
mvn -B verify -P it_tests -Dfailsafe.forkCount=4C
```
See [DEVELOPER.md](DEVELOPER.md) for more details on building and testing locally.

## Contributing

To build/release read [DEVELOPER.md](DEVELOPER.md).

Please read [CONTRIBUTING.md](CONTRIBUTING.md) for details on the process for submitting pull requests to us.

## Authors

See the list
of [contributors](https://github.com/SchweizerischeBundesbahnen/spring-cloud-stream-binder/graphs/contributors) who
participated in this project.

## License

This project is licensed under the Apache License, Version 2.0. - See the [LICENSE](LICENSE) file for details.

## Code of Conduct

[![Contributor Covenant](https://img.shields.io/badge/Contributor%20Covenant-v1.4%20adopted-ff69b4.svg)](CODE_OF_CONDUCT.md)
Please note that this project is released with a Contributor Code of Conduct. By participating in this project you agree
to abide by its terms.

## Support

Open an issue at https://github.com/SchweizerischeBundesbahnen/spring-cloud-stream-binder/issues

## Links

[Java profiler](https://www.ej-technologies.com/jprofiler) used to improve performance: [![JProfiler](https://www.ej-technologies.com/images/product_banners/jprofiler_small.png)](https://www.ej-technologies.com/jprofiler)
