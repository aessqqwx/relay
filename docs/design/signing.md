# Как сохранить подпись Relay

Все версии для обновления поверх существующей установки должны иметь один сертификат. У опубликованных ранее debug APK ключи зависят от машины. Перед сменой ключа сохрани настройки и тексты по [инструкции](../../README.md).

1. Если у тебя уже есть постоянный ключ, используй его. Иначе на своём компьютере с JDK 17 в отдельной папке вне репозитория создай PKCS12. Запомни alias `relay`. Задай длинный случайный пароль в запросе keytool.

   ```sh
   keytool -genkeypair -storetype PKCS12 -keystore relay.p12 -alias relay -keyalg RSA -keysize 3072 -validity 12000
   keytool -list -v -keystore relay.p12 -alias relay
   ```

2. Сохрани ключ на двух зашифрованных носителях. Храни пароль и alias в менеджере паролей. На копии повтори вторую команду и сравни SHA-256 сертификата. Из GitHub Secrets извлечь копию впоследствии нельзя.
3. Открой [Settings → Secrets and variables → Actions](https://github.com/aessqqwx/relay/settings/secrets/actions). В **New repository secret** создай `RELAY_KEYSTORE_PASSWORD` с паролем и `RELAY_KEYSTORE_B64` со значением команды ниже. Base64 содержит закрытый ключ. Не отправляй его в чат и не сохраняй в репозитории.

   ```sh
   openssl base64 -A -in relay.p12
   ```

   Для Windows PowerShell выполни `[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\relay.p12)))`. Для существующего ключа с другим alias добавь `RELAY_KEY_ALIAS`, с другим паролем ключа — `RELAY_KEY_PASSWORD`. Полезно закрепить SHA-256 сертификата из keytool в переменной Actions `RELAY_CERT_SHA256` в нижнем регистре без двоеточий.
4. Ограничь запись в main и изменение workflow доверенными участниками. Проверь код и дважды запусти **Android APK → Run workflow → main**. Скачай два артефакта `relay-release`. Сравни строки `Signing certificate SHA-256` в журналах или выполни для каждого APK `apksigner verify --print-certs файл.apk`. Сравнивай отпечатки сертификатов. Хэши самих файлов могут различаться.
5. Если ключа ещё нет, проверки и сборка для тестирования работают без него. Для обновлений с постоянной подписью устанавливай только `relay-release`. При частичной настройке, неверном пароле или другом закреплённом сертификате подпись прерывается.

Для автоматического сравнения двух распакованных сборок на Linux с Android SDK задай `ANDROID_HOME` и выполни `tools/compare-signers.sh first.apk second.apk`.
