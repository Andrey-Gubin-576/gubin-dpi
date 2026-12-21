# Подготовка репозитория к `git init`

Проект подготовлен для публикации: локальные Gradle/NDK build-каталоги и личные настройки исключены через `.gitignore`; включённые Telegram JNI-библиотеки оставлены в исходниках, так как без них APK не соберётся. Keystore, пароль и APK в каталог проекта не помещались.

Распакуйте `gubin-dpi-source.zip`, войдите в появившийся каталог `gubin-dpi` и выполните:

```bash
git init -b main
git add .
git status --short
git commit -m "Prepare gubin-dpi Android release"
```

Перед первым push создайте пустой репозиторий на GitHub и привяжите его обычным способом:

```bash
git remote add origin https://github.com/OWNER/REPOSITORY.git
git push -u origin main
```

Замените `OWNER/REPOSITORY` на реальный адрес. Авторизуйтесь через Git Credential Manager, SSH-ключ или GitHub CLI; не вставляйте токены в URL, исходники, коммиты или чат. Любой ранее раскрытый токен необходимо отозвать. Не загружайте `/home/user/gubin-dpi-release.jks` или файл с паролем; храните резервную копию keystore безопасно — без него обновления нельзя будет подписывать тем же ключом.
