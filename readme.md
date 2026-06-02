<div align="center">

# SimpleVoiceChat 1.6.4

### Бекпорт SimpleVoiceChat для Minecraft 1.6.4 на Java 8

[![Minecraft 1.6.4](https://img.shields.io/badge/Minecraft-1.6.4-3fb950?style=for-the-badge)](https://publicevo.online)
[![Java 8](https://img.shields.io/badge/Java-8-f89820?style=for-the-badge)](https://www.oracle.com/java/technologies/javase/javase8-archive-downloads.html)
[![Forge 9.11.1.964](https://img.shields.io/badge/Forge-9.11.1.964-d18f1d?style=for-the-badge)](https://files.minecraftforge.net/)
[![Discord](https://img.shields.io/badge/Discord-dsc.gg%2Fpublicevo-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://dsc.gg/publicevo)

![SimpleVoiceChat 1.6.4 Screenshot](https://i.ibb.co.com/4ZBxpXvv/Screenshot-1.png)

</div>

> Заходи на наш сервер Minecraft с версий `1.6.4-latest`  
> **IP:** `publicevo.online`

## О проекте

Это standalone-репозиторий с очищенной сборкой и исходниками бекпорта `SimpleVoiceChat` для `Minecraft 1.6.4` под `Java 8`.

Из репозитория убрано всё лишнее от современного multi-loader upstream: здесь оставлены только файлы, которые реально нужны для сборки legacy-версии.

## Что осталось в репозитории

- `legacy-1.6.4/upstream-src` - основной Gradle-проект для сборки мода
- `legacy-1.6.4/tools` - утилита, которая понижает версию байткода bundled-зависимости до совместимой с legacy-окружением

## Требования для сборки

- `JDK 8`
- установленный клиент `Minecraft 1.6.4` в стандартном лаунчере
- локальные файлы версии в `%APPDATA%\\.minecraft\\versions\\1.6.4\\`
- legacy assets в `%APPDATA%\\.minecraft\\assets\\`

## Сборка

```powershell
cd legacy-1.6.4\upstream-src
.\gradlew.bat build
```

Готовые артефакты будут в:

```text
legacy-1.6.4\upstream-src\build\libs\
```

Основные файлы сборки:

- `simple-voice-chat-1.6.4-<version>.jar`
- `simple-voice-chat-1.6.4-<version>-all.jar`

## Примечание

Проект ориентирован именно на legacy-ветку `1.6.4` и не содержит исходники современных Fabric / Forge / NeoForge / Bukkit / Velocity модулей из оригинального upstream-репозитория.
