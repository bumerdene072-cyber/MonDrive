package mn.mondrive.app;

/** Шинэчлэл болон сувгийн жагсаалт татах GitHub репо. Репогийн нэр өөр бол эндээс солино. */
final class Config {
    static final String REPO = "bumerdene072-cyber/MonDrive";
    static final String RELEASE = "https://github.com/" + REPO + "/releases/latest/download/";
    static final String VERSION_URL = RELEASE + "version.json";
    static final String APK_URL = RELEASE + "MonDrive.apk";
    static final String CHANNELS_URL = "https://raw.githubusercontent.com/" + REPO + "/main/app/assets/channels.json";

    static final String YOUTUBE = "https://m.youtube.com/";
    static final String YOUTUBE_TV = "https://www.youtube.com/tv";
    static final String YOUTUBE_TV_UA =
            "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/94.0.4606.128 Safari/537.36 WebAppManager";
    static final String NETFLIX = "https://www.netflix.com/browse"; // нэвтрээгүй бол нэвтрэх хуудас руу шилжинэ
    // /data=!5m1!1e1 нь замын түгжрэлийн давхаргыг асаана.
    static final String WEATHER = "https://gogo.mn/weather";
    static final String VALUT = "https://gogo.mn/exchange";
    static final String MAPS = "https://www.google.com/maps/@47.9186,106.9177,13z/data=!5m1!1e1?hl=mn";

    /** Видеог хаах / буцааж нээх хурд (м/с). */
    static final float GUARD_ON = 2.8f;   // ~10 км/ц
    static final float GUARD_OFF = 1.1f;  // ~4 км/ц

    private Config() {}
}
