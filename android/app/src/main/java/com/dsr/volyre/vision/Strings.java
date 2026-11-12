package com.dsr.volyre.vision;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Launcher / in-game menu texts in other languages. Everything is written in English in the code; tr() swaps the
 * known labels for the chosen language (ui_language in settings.txt, "auto" = the phone's language) and leaves
 * anything it does not know (long notes, file paths, driver names) as it is.
 */
final class Strings {
    private Strings() {}

    /** Settings values of ui_language and the names shown for them (each in its own language). */
    static final String[] UI = {"auto", "en", "es", "fr", "de", "it", "pt", "ru", "ja", "ko", "zh"};
    static final String[] UI_SHOWN = {"AUTO", "ENGLISH", "ESPAÑOL", "FRANÇAIS", "DEUTSCH", "ITALIANO", "PORTUGUÊS", "РУССКИЙ", "日本語", "한국어", "中文"};
    /** Game language: the language code the game asks the system for, and its name. */
    static final String[] GAME = {"en-US", "ja", "fr", "de", "it", "es", "es-419", "ko", "pt", "ru", "zh-CN", "zh-TW"};
    static final String[] GAME_SHOWN = {"ENGLISH", "日本語", "FRANÇAIS", "DEUTSCH", "ITALIANO", "ESPAÑOL", "ESPAÑOL (LATAM)", "한국어", "PORTUGUÊS", "РУССКИЙ", "简体中文", "繁體中文"};

    // English, then es fr de it pt ru ja ko zh
    private static final String[] ORDER = {"es", "fr", "de", "it", "pt", "ru", "ja", "ko", "zh"};
    private static final String[][] TABLE = {
        {"PLAY", "JUGAR", "JOUER", "SPIELEN", "GIOCA", "JOGAR", "ИГРАТЬ", "プレイ", "플레이", "开始游戏"},
        {"SETTINGS", "AJUSTES", "PARAMÈTRES", "EINSTELLUNGEN", "IMPOSTAZIONI", "CONFIGURAÇÕES", "НАСТРОЙКИ", "設定", "설정", "设置"},
        {"GAME FILES", "ARCHIVOS DEL JUEGO", "FICHIERS DU JEU", "SPIELDATEIEN", "FILE DI GIOCO", "ARQUIVOS DO JOGO", "ФАЙЛЫ ИГРЫ", "ゲームファイル", "게임 파일", "游戏文件"},
        {"CREDITS", "CRÉDITOS", "CRÉDITS", "MITWIRKENDE", "CREDITI", "CRÉDITOS", "АВТОРЫ", "クレジット", "제작진", "制作人员"},
        {"BACK", "ATRÁS", "RETOUR", "ZURÜCK", "INDIETRO", "VOLTAR", "НАЗАД", "戻る", "뒤로", "返回"},
        {"GRAPHICS", "GRÁFICOS", "GRAPHISMES", "GRAFIK", "GRAFICA", "GRÁFICOS", "ГРАФИКА", "グラフィック", "그래픽", "画质"},
        {"CONTROLS", "CONTROLES", "COMMANDES", "STEUERUNG", "COMANDI", "CONTROLES", "УПРАВЛЕНИЕ", "操作", "조작", "操控"},
        {"DRIVER", "CONTROLADOR", "PILOTE", "TREIBER", "DRIVER", "DRIVER", "ДРАЙВЕР", "ドライバー", "드라이버", "驱动"},
        {"LANGUAGE", "IDIOMA", "LANGUE", "SPRACHE", "LINGUA", "IDIOMA", "ЯЗЫК", "言語", "언어", "语言"},
        {"MUSIC", "MÚSICA", "MUSIQUE", "MUSIK", "MUSICA", "MÚSICA", "МУЗЫКА", "音楽", "음악", "音乐"},
        {"FULL SCREEN", "PANTALLA COMPLETA", "PLEIN ÉCRAN", "VOLLBILD", "SCHERMO INTERO", "TELA CHEIA", "ПОЛНЫЙ ЭКРАН", "フルスクリーン", "전체 화면", "全屏"},
        {"ON", "SÍ", "OUI", "AN", "SÌ", "LIGADO", "ВКЛ", "オン", "켜짐", "开"},
        {"OFF", "NO", "NON", "AUS", "NO", "DESLIGADO", "ВЫКЛ", "オフ", "꺼짐", "关"},
        {"DISPLAY MODE", "MODO DE PANTALLA", "MODE D'AFFICHAGE", "ANZEIGEMODUS", "MODALITÀ SCHERMO", "MODO DE EXIBIÇÃO", "РЕЖИМ ЭКРАНА", "表示モード", "화면 모드", "显示模式"},
        {"STRETCH TO FILL", "AJUSTAR A PANTALLA", "REMPLIR L'ÉCRAN", "BILDSCHIRM FÜLLEN", "RIEMPI LO SCHERMO", "PREENCHER A TELA", "РАСТЯНУТЬ НА ЭКРАН", "画面に合わせる", "화면에 맞추기", "拉伸填充"},
        {"FPS COUNTER", "CONTADOR DE FPS", "COMPTEUR FPS", "FPS-ANZEIGE", "CONTATORE FPS", "CONTADOR DE FPS", "СЧЁТЧИК FPS", "FPS表示", "FPS 표시", "帧率显示"},
        {"FPS LOCK", "LÍMITE DE FPS", "LIMITE DE FPS", "FPS-LIMIT", "LIMITE FPS", "LIMITE DE FPS", "ЛИМИТ FPS", "FPS制限", "FPS 제한", "帧率上限"},
        {"SHOW COUNTER", "MOSTRAR CONTADOR", "AFFICHER LE COMPTEUR", "ANZEIGE EINBLENDEN", "MOSTRA CONTATORE", "MOSTRAR CONTADOR", "ПОКАЗАТЬ СЧЁТЧИК", "カウンターを表示", "카운터 표시", "显示计数器"},
        {"GAME LANGUAGE", "IDIOMA DEL JUEGO", "LANGUE DU JEU", "SPIELSPRACHE", "LINGUA DEL GIOCO", "IDIOMA DO JOGO", "ЯЗЫК ИГРЫ", "ゲームの言語", "게임 언어", "游戏语言"},
        {"LAUNCHER LANGUAGE", "IDIOMA DEL LAUNCHER", "LANGUE DU LAUNCHER", "LAUNCHER-SPRACHE", "LINGUA DEL LAUNCHER", "IDIOMA DO LAUNCHER", "ЯЗЫК ЛАУНЧЕРА", "ランチャーの言語", "런처 언어", "启动器语言"},
        {"AUTO", "AUTO", "AUTO", "AUTO", "AUTO", "AUTO", "АВТО", "自動", "자동", "自动"},
        {"CHECK FOR UPDATES", "BUSCAR ACTUALIZACIONES", "RECHERCHER DES MISES À JOUR", "NACH UPDATES SUCHEN", "CERCA AGGIORNAMENTI", "BUSCAR ATUALIZAÇÕES", "ПРОВЕРИТЬ ОБНОВЛЕНИЯ", "アップデートを確認", "업데이트 확인", "检查更新"},
        {"UPDATE AVAILABLE", "ACTUALIZACIÓN DISPONIBLE", "MISE À JOUR DISPONIBLE", "UPDATE VERFÜGBAR", "AGGIORNAMENTO DISPONIBILE", "ATUALIZAÇÃO DISPONÍVEL", "ДОСТУПНО ОБНОВЛЕНИЕ", "アップデートあり", "업데이트 가능", "有可用更新"},
        {"UPDATE NOW", "ACTUALIZAR YA", "METTRE À JOUR", "JETZT UPDATEN", "AGGIORNA ORA", "ATUALIZAR AGORA", "ОБНОВИТЬ", "今すぐ更新", "지금 업데이트", "立即更新"},
        {"LATER", "MÁS TARDE", "PLUS TARD", "SPÄTER", "PIÙ TARDI", "DEPOIS", "ПОЗЖЕ", "あとで", "나중에", "稍后"},
        {"VERSION", "VERSIÓN", "VERSION", "VERSION", "VERSIONE", "VERSÃO", "ВЕРСИЯ", "バージョン", "버전", "版本"},
        {"UP TO DATE", "ACTUALIZADO", "À JOUR", "AKTUELL", "AGGIORNATO", "ATUALIZADO", "ВЕРСИЯ АКТУАЛЬНА", "最新です", "최신 버전", "已是最新"},
        {"NO CONNECTION", "SIN CONEXIÓN", "PAS DE CONNEXION", "KEINE VERBINDUNG", "NESSUNA CONNESSIONE", "SEM CONEXÃO", "НЕТ СОЕДИНЕНИЯ", "接続なし", "연결 없음", "无网络连接"},
        {"IMPORT SAVE FILE", "IMPORTAR PARTIDA", "IMPORTER UNE SAUVEGARDE", "SPIELSTAND IMPORTIEREN", "IMPORTA SALVATAGGIO", "IMPORTAR SAVE", "ИМПОРТ СОХРАНЕНИЯ", "セーブをインポート", "세이브 가져오기", "导入存档"},
        {"QUIT TO LAUNCHER", "SALIR AL LAUNCHER", "QUITTER VERS LE LAUNCHER", "ZUM LAUNCHER", "ESCI AL LAUNCHER", "SAIR PARA O LAUNCHER", "В ЛАУНЧЕР", "ランチャーへ戻る", "런처로 나가기", "返回启动器"},
        {"RESUME", "CONTINUAR", "REPRENDRE", "FORTSETZEN", "RIPRENDI", "CONTINUAR", "ПРОДОЛЖИТЬ", "再開", "계속", "继续"},
        {"PAUSED", "PAUSA", "PAUSE", "PAUSIERT", "PAUSA", "PAUSADO", "ПАУЗА", "ポーズ", "일시정지", "已暂停"},
        {"TOUCH CONTROLS", "CONTROLES TÁCTILES", "COMMANDES TACTILES", "TOUCH-STEUERUNG", "COMANDI TOUCH", "CONTROLES DE TOQUE", "СЕНСОРНОЕ УПРАВЛЕНИЕ", "タッチ操作", "터치 조작", "触控操作"},
        {"CAMERA", "CÁMARA", "CAMÉRA", "KAMERA", "TELECAMERA", "CÂMERA", "КАМЕРА", "カメラ", "카메라", "镜头"},
        {"DISPLAY", "PANTALLA", "AFFICHAGE", "ANZEIGE", "SCHERMO", "TELA", "ЭКРАН", "表示", "화면", "显示"},
        {"PERFORMANCE", "RENDIMIENTO", "PERFORMANCES", "LEISTUNG", "PRESTAZIONI", "DESEMPENHO", "ПРОИЗВОДИТЕЛЬНОСТЬ", "パフォーマンス", "성능", "性能"},
        {"QUALITY PRESET", "PRESET DE CALIDAD", "PRÉRÉGLAGE QUALITÉ", "QUALITÄTSPROFIL", "PRESET QUALITÀ", "PREDEFINIÇÃO DE QUALIDADE", "ПРЕСЕТ КАЧЕСТВА", "品質プリセット", "품질 프리셋", "画质预设"},
        {"TEXTURE QUALITY", "CALIDAD DE TEXTURAS", "QUALITÉ DES TEXTURES", "TEXTURQUALITÄT", "QUALITÀ TEXTURE", "QUALIDADE DAS TEXTURAS", "КАЧЕСТВО ТЕКСТУР", "テクスチャ品質", "텍스처 품질", "纹理质量"},
        {"FILTERING", "FILTRADO", "FILTRAGE", "FILTERUNG", "FILTRAGGIO", "FILTRAGEM", "ФИЛЬТРАЦИЯ", "フィルタリング", "필터링", "过滤"},
        {"FRAME RATE", "FOTOGRAMAS", "IMAGES PAR SECONDE", "BILDRATE", "FRAME RATE", "TAXA DE QUADROS", "ЧАСТОТА КАДРОВ", "フレームレート", "프레임 레이트", "帧率"},
        {"EXPOSURE", "EXPOSICIÓN", "EXPOSITION", "BELICHTUNG", "ESPOSIZIONE", "EXPOSIÇÃO", "ЭКСПОЗИЦИЯ", "露出", "노출", "曝光"},
    };

    private static volatile Map<String, String> sMap = null;  // null = English

    /** `setting` is the ui_language value ("auto", "en", "es", ...). */
    static void setLanguage(String setting) {
        String lang = setting == null ? "auto" : setting;
        if (lang.equals("auto")) lang = Locale.getDefault().getLanguage();
        int col = -1;
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i].equals(lang)) col = i;
        if (col < 0) {
            sMap = null;
            return;
        }
        HashMap<String, String> m = new HashMap<>();
        for (String[] row : TABLE) m.put(row[0], row[col + 1]);
        sMap = m;
    }

    static String tr(String s) {
        Map<String, String> m = sMap;
        if (m == null || s == null) return s;
        String t = m.get(s);
        return t != null ? t : s;
    }
}
