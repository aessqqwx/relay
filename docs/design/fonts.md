# Шрифты Relay

Оба файла входят в APK и работают без сети. SIL Open Font License 1.1 разрешает распространять шрифты вместе с приложением при сохранении уведомления об авторских правах и текста лицензии.

| Роль | Шрифт и вес | Источник и лицензия |
| --- | --- | --- |
| Заголовки | Montserrat Black 9.000, 900 | Уже в проекте. [Авторы](https://github.com/JulietaUla/Montserrat) · [OFL](../../app/src/main/assets/Montserrat-OFL.txt) |
| Акцент «Совсем рядом.» | Cormorant Garamond Medium Italic 4.001, 500 | [Google Fonts](https://github.com/google/fonts/tree/main/ofl/cormorantgaramond) · [OFL](../../app/src/main/assets/licenses/CormorantGaramond-OFL.txt) |

В [прототипе интро](relay-intro-preview.html) используется именно Cormorant Garamond Italic. В ресурсах Android исходный файл `CormorantGaramond-Italic[wght].ttf` получил имя `cormorant_italic.ttf`. Содержимое файла сохранено. Исходная ревизия проекта Cormorant по METADATA.pb — [6d210fd](https://github.com/CatharsisFonts/Cormorant/commit/6d210fd3550b7358ca62d6ba3e354ec1ec940813).

Проверка таблиц шрифтов через FontTools подтвердила наличие всех 33 букв русского алфавита в обоих регистрах, включая Ё и ё, а также всех символов обеих фраз интро. В таблице `fvar` у Montserrat есть Black с весом 900, у Cormorant Garamond — Medium Italic с весом 500. У второго файла в `OS/2` установлен признак курсива. Вес нужно задать явно, поскольку по умолчанию переменные шрифты используют 100 и 300 соответственно.
