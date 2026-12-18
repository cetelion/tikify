# Zene – saját Spotify + TikTok lejátszó

1. Spotify Developer Dashboard → új app. Redirect URI: zeneapp://callback ; Android package: hu.sajat.zene ;
   add meg a debug kulcs SHA1 ujjlenyomatát (Android Studio → Gradle → signingReport) ; jelöld be az "Android SDK" API-t.
2. A Client ID-t írd be: app/src/main/java/hu/sajat/zene/Config.kt
3. Töltsd le a Spotify Android SDK-t (github.com/spotify/android-sdk), a spotify-app-remote-release-*.aar fájlt másold az app/libs mappába,
   (a build *.aar-t keres az app/libs mappában). Ellenőrizd a com.spotify.android:auth verzióját is.
4. Nyisd meg Android Studióban (a Gradle wrapper automatikusan létrejön), futtasd a telefonra.

## TikTok-hang a listákban
A + gomb a TikTok fülön elmenti a képernyő közepén lévő videó linkjét és hangjának nevét. Lejátszáskor a videó saját hangja szól a
rejtett TikTok-lejátszóból (előtér-szolgáltatás + látszólagos "mindig látható" oldal tartja életben), a vége után a sor lép tovább.
