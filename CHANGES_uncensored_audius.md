# Поиск, ключи, треки без цензуры

НЕ СКОМПИЛИРОВАНО: в среде правок не было Android SDK и сети. Запусти `./gradlew :app:compileDebugKotlin`.

- app/build.gradle.kts: NewPipeExtractor v0.27.2
- music/NewPipeClient.kt: Localization ru-UA, ContentCountry UA
- music/MusicModels.kt: источник AUDIUS
- music/RestCatalogs.kt: AudiusCatalog
- music/MusicCatalog.kt: preferUncensored (по умолчанию вкл)
- music/MultiSourceMusicRepository.kt: Audius, testSource, частичная выдача при ошибках, склейка с explicit
- music/StreamLinkResolver.kt: censoredModifiers, бонус +15, matchUncensored, прямой поток Audius
- player/StreamResolver.kt: findUncensored / forceUncensored
- player/JarvisAudioPlayer.kt: замена текущего трека
- ui/TrackSheet.kt: «Найти без цензуры»
- ui/catalog/SourceUi.kt: Audius, «нужен ключ», «Проверить», переключатель, скелет TopHit
- ui/catalog/MusicSearchScreen.kt: секция «Альбомы»
- ui/catalog/MusicSearchViewModel.kt: ошибки площадок видны сразу
- ui/catalog/CatalogRows.kt: компактный «+N»
- ui/dotify/DotifyPlayerAndLyrics.kt: «E» только у explicit (раньше всегда), бейдж источника
