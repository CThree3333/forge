package forge.util;

import forge.ImageKeys;
import forge.StaticData;
import forge.card.CardEdition;
import forge.gui.FThreads;
import forge.item.IPaperCard;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.properties.ForgePreferences;
import forge.model.FModel;

import java.io.File;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.regex.Pattern;

public abstract class ImageFetcher {
    // see https://scryfall.com/docs/api/languages and
    // https://en.wikipedia.org/wiki/List_of_ISO_639-1_codes
    private static final HashMap<String, String> langCodeMap = new HashMap<>();
    protected static final boolean disableHostedDownload = true;
    protected static Date scryfallCooldownTime = null;
    private static final HashSet<String> fetching = new HashSet<>();

    static {
        langCodeMap.put("en-US", "en");
        langCodeMap.put("es-ES", "es");
        langCodeMap.put("fr-FR", "fr");
        langCodeMap.put("de-DE", "de");
        langCodeMap.put("it-IT", "it");
        langCodeMap.put("pt-BR", "pt");
        langCodeMap.put("ja-JP", "ja");
        langCodeMap.put("ko-KR", "ko");
        langCodeMap.put("ru-RU", "ru");
        langCodeMap.put("zh-CN", "zhs");
        langCodeMap.put("zh-HK", "zht");
    }

    private HashMap<String, HashSet<Callback>> currentFetches = new HashMap<>();

    private String getScryfallDownloadURL(PaperCard c, String face, boolean useArtCrop, boolean hasSetLookup, String imagePath, ArrayList<String> downloadUrls) {
        StaticData data = StaticData.instance();
        CardEdition edition = data.getEditions().get(c.getEdition());
        if (edition == null) // Edition does not exist - some error occurred with card data
            return null;

        // For Simplified Chinese, use mtgch.com (SBWSZ) localized card images ONLY.
        // mtgch renders a Chinese image for virtually any card it has translated. If it
        // has none, we intentionally add no Scryfall fallback and return here, so the card
        // falls back to Forge's generated (Chinese-text) face rather than an English scan.
        // Only a lightweight marker is emitted here (no network on the EDT); the actual
        // lookup happens on the download thread via resolveMtgchImageUrl().
        if ("zhs".equals(getUiImageLangCode())) {
            String setCode = edition.getScryfallCode();
            String marker = buildMtgchMarker(setCode, c.getCollectorNumber(), face, useArtCrop);
            if (marker != null && !downloadUrls.contains(marker)) {
                downloadUrls.add(marker);
            }
            // Original-language image as the ART source: when mtgch has no Chinese image, this
            // downloads so the composed face (real art + injected Chinese text) has real art to
            // crop instead of the placeholder. The composed face is forced in CardRenderer for
            // cards lacking a recorded Chinese image, so this scan is never blitted as-is.
            String artUrl = ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallDownloadUrl(c, face, setCode, edition.getCardsLangCode(), useArtCrop);
            if (!downloadUrls.contains(artUrl)) {
                downloadUrls.add(artUrl);
            }
            return null;
        }

        if (hasSetLookup) {
            // Always try the requested print first. The old fallback skipped it
            // entirely and went straight to alternate prints, which can fetch
            // the wrong frame.
            addScryfallUrl(c, face, useArtCrop, downloadUrls);

            List<PaperCard> clones = StaticData.instance().getCommonCards().getAllCards(c);
            for (PaperCard pc : clones) {
                if (c.getEdition().equalsIgnoreCase(pc.getEdition())) {
                    continue;
                }
                if (!shouldTryScryfallSetLookupCandidate(c, pc)) {
                    continue;
                }
                addScryfallUrl(pc, face, useArtCrop, downloadUrls);
            }
        } else {
            addScryfallUrl(c, face, useArtCrop, downloadUrls);
            String setCode = edition.getScryfallCode();
            downloadUrls.add(ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallDownloadUrl(c, face, setCode, "", useArtCrop));
        }
        return null;
    }

    private void addScryfallUrl(PaperCard card, String face, boolean useArtCrop, ArrayList<String> downloadUrls) {
        CardEdition edition = StaticData.instance().getEditions().get(card.getEdition());
        if (edition == null) {
            return;
        }

        String setCode = edition.getScryfallCode();
        String langCode = edition.getCardsLangCode();
        // Prefer the printing in the selected UI language (e.g. zh-CN -> "zhs") when one exists.
        // Scryfall 404s for cards never printed in that language, so the edition-default URL
        // added below acts as the automatic fallback (localized-if-available, else original).
        String uiLangCode = getUiImageLangCode();
        if (uiLangCode != null && !uiLangCode.equalsIgnoreCase(langCode)) {
            String localizedUrl = ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallDownloadUrl(card, face, setCode, uiLangCode, useArtCrop);
            if (!downloadUrls.contains(localizedUrl)) {
                downloadUrls.add(localizedUrl);
            }
        }
        String primaryUrl = ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallDownloadUrl(card, face, setCode, langCode, useArtCrop);
        if (!downloadUrls.contains(primaryUrl)) {
            downloadUrls.add(primaryUrl);
        }
    }

    /** Maps the selected UI language to a Scryfall language code (e.g. zh-CN -> "zhs"),
     *  or null for English/unknown so behaviour is unchanged for English users. */
    private static String getUiImageLangCode() {
        try {
            String ui = FModel.getPreferences().getPref(ForgePreferences.FPref.UI_LANGUAGE);
            String code = langCodeMap.get(ui);
            return (code == null || code.equals("en")) ? null : code;
        } catch (Throwable t) {
            return null;
        }
    }

    protected boolean shouldTryScryfallSetLookupCandidate(PaperCard requestedCard, PaperCard candidate) {
        return true;
    }

    // --- mtgch.com (SBWSZ) localized Chinese card images ---------------------
    /** Prefix for the lightweight placeholder added on the EDT. Resolved to a real
     *  image URL on the download thread by {@link #resolveMtgchImageUrl(String)}.
     *  Form: "MTGCH:&lt;set&gt;/&lt;collector&gt;/&lt;face&gt;/&lt;size&gt;". */
    public static final String MTGCH_MARKER_PREFIX = "MTGCH:";
    /** Maps a pending download's destination path to the requesting image key, so the
     *  download thread can record (by image key) when a Chinese mtgch image succeeds. */
    public static final Map<String, String> pendingKeyByDest = new java.util.concurrent.ConcurrentHashMap<>();
    /** Caches set/collector -> Scryfall id (empty string = looked up, none found). */
    private static final Map<String, String> mtgchIdCache = new java.util.concurrent.ConcurrentHashMap<>();
    private static String mtgchStr(String body, String key) {
        java.util.regex.Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(body);
        return m.find() ? jsonUnescape(m.group(1)) : null;
    }
    private static String jsonUnescape(String s) {
        if (s == null) return null;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case '"': b.append('"'); break;
                    case '\\': b.append('\\'); break;
                    case '/': b.append('/'); break;
                    case 'u':
                        if (i + 4 < s.length()) {
                            try {
                                b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException e) {
                                b.append("\\u");
                            }
                        } else {
                            b.append("\\u");
                        }
                        break;
                    default: b.append(n);
                }
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }
    private static String stripHtml(String s) {
        if (s == null) return null;
        s = s.replaceAll("(?i)</p>\\s*<p>", "\n").replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", "");
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").trim();
    }
    private static boolean hasCjk(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= 0x3400 && s.charAt(i) <= 0x9FFF) return true;
        }
        return false;
    }
    /** mtgch's printing-specific "zhs" fields are sometimes filled with English when a card
     *  had no official Chinese printing; the canonical "atomic" field then holds the real
     *  Chinese. Prefer whichever value actually contains Chinese characters. */
    private static String pickChinese(String zhs, String atomic) {
        if (hasCjk(zhs)) return zhs;
        if (hasCjk(atomic)) return atomic;
        return (zhs != null && !zhs.isEmpty()) ? zhs : atomic;
    }

    static String buildMtgchMarker(String setCode, String collectorNumber, String face, boolean useArtCrop) {
        if (setCode == null || setCode.isEmpty() || collectorNumber == null || collectorNumber.isEmpty()) {
            return null;
        }
        String facePart = "back".equalsIgnoreCase(face) ? "back" : "front";
        String size = useArtCrop ? "art_crop" : "large";
        return MTGCH_MARKER_PREFIX + setCode.toLowerCase() + "/" + collectorNumber + "/" + facePart + "/" + size;
    }

    /** Resolve an {@link #MTGCH_MARKER_PREFIX} marker to a concrete mtgch zhs webp image
     *  URL, or null when mtgch has no entry / the lookup failed. Performs a network call,
     *  so it must only be invoked off the EDT (i.e. from the download task). */
    public static String resolveMtgchImageUrl(String marker) {
        try {
            String spec = marker.startsWith(MTGCH_MARKER_PREFIX) ? marker.substring(MTGCH_MARKER_PREFIX.length()) : marker;
            String[] parts = spec.split("/");
            if (parts.length < 4) {
                return null;
            }
            String setCode = parts[0];
            String collector = parts[1];
            String face = parts[2];
            String size = parts[3];
            String cacheKey = setCode + "/" + collector;
            String id = mtgchIdCache.get(cacheKey);
            if (id == null) {
                id = fetchMtgch(setCode, collector); // also injects Chinese text into CardTranslation
                mtgchIdCache.put(cacheKey, id == null ? "" : id);
            }
            if (id == null || id.isEmpty()) {
                return null;
            }
            String shard = id.charAt(0) + "/" + id.charAt(1);
            return "https://images.mtgch.com/zhs/" + size + "/" + face + "/" + shard + "/" + id + ".webp";
        } catch (Throwable t) {
            return null;
        }
    }

    /** Fetch a card's mtgch record (view=1): returns the Scryfall id (for building the zhs
     *  image URL) and, as a side effect, injects the card's Chinese name/type/oracle text into
     *  CardTranslation so the composed face renders Chinese even without a Chinese image.
     *  Prefers the printing-specific "zhs" fields, falling back to the canonical "atomic" ones. */
    private static String fetchMtgch(String setCode, String collector) {
        java.net.HttpURLConnection conn = null;
        try {
            java.net.URL url = new java.net.URL("https://mtgch.com/api/v1/card/" + setCode + "/" + collector + "/?view=1");
            conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", BuildInfo.getUserAgent());
            if (conn.getResponseCode() != java.net.HttpURLConnection.HTTP_OK) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(conn.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = r.read(buf)) != -1) {
                    sb.append(buf, 0, n);
                    if (sb.length() > 262144) { // cap body size
                        break;
                    }
                }
            }
            String body = sb.toString();
            // English name (top-level "name" key) is how CardTranslation is keyed.
            String enName = mtgchStr(body, "name");
            String cnName = pickChinese(mtgchStr(body, "name_zhs"), mtgchStr(body, "name_atomic"));
            String cnType = pickChinese(mtgchStr(body, "type_line_zhs"), mtgchStr(body, "type_line_atomic"));
            String cnOracle = stripHtml(pickChinese(mtgchStr(body, "oracle_text_zhs_html"), mtgchStr(body, "oracle_text_atomic_html")));
            if (enName != null && !CardTranslation.hasTranslatedName(enName)) {
                CardTranslation.putRuntimeTranslation(enName, cnName, cnType, cnOracle);
            }
            java.util.regex.Matcher m = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F-]{32,})\"").matcher(body);
            return m.find() ? m.group(1) : null;
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static String getPlanechaseFilename(final String cardName) {
        return cardName.replace(" ", "_").replace("'", "")
                .replace("-", "").replace("!", "").replace(":", "") + ".jpg";
    }

    public void fetchImage(final String imageKey, final Callback callback) {
        FThreads.assertExecutedByEdt(true);

        if (FModel.getPreferences().getPrefBoolean(ForgePreferences.FPref.UI_DISABLE_CARD_IMAGES))
            return;

        if (!FModel.getPreferences().getPrefBoolean(ForgePreferences.FPref.UI_ENABLE_ONLINE_IMAGE_FETCHER))
            return;

        // Fake card (like the ante prompt) trying to be "fetched"
        if (imageKey.length() < 2)
            return;
        if (imageKey.startsWith(ImageKeys.BOOSTER_PREFIX)) {
            final ArrayList<String> downloadUrls = new ArrayList<>();
            final String filename = imageKey.substring(ImageKeys.BOOSTER_PREFIX.length());
            // Look up the download URL from booster-images.txt
            final List<String> boosterFileContent = FileUtil.readFile(ForgeConstants.IMAGE_LIST_QUEST_BOOSTERS_FILE);

            for (String line : boosterFileContent) {
                boolean exactMatch = line.endsWith(filename);
                boolean filenameHasNoExtension = filename.lastIndexOf('.') == -1;
                boolean matchesWithExtension = line.matches(".*" + Pattern.quote(filename) + "\\.[^.]+$");

                if (exactMatch || (filenameHasNoExtension && matchesWithExtension)) {
                    if (line.startsWith("http")) {
                        downloadUrls.add(line);
                    } else {
                        downloadUrls.add(ForgeConstants.GITHUB_ASSETS_BASE + "images/boosters/" + line);
                    }
                    break;
                }
            }

            if (downloadUrls.isEmpty()) {
                System.err.println("No booster image URL found for: " + filename);
                return;
            }

            FileUtil.ensureDirectoryExists(ForgeConstants.CACHE_BOOSTER_PICS_DIR);
            File destFile = new File(ForgeConstants.CACHE_BOOSTER_PICS_DIR, filename);
            System.out.println("Destination File " + destFile.getAbsolutePath() + " exists: " + destFile.exists());
            if (destFile.exists())
                return;
            setupObserver(destFile.getAbsolutePath(), callback, downloadUrls);
            return;
        }
        if (imageKey.equalsIgnoreCase("t:null"))
            return;

        // PlanechaseBG file...
        final ArrayList<String> downloadUrls = new ArrayList<>();
        if (imageKey.startsWith("PLANECHASEBG:")) {
            final String cardName = imageKey.substring("PLANECHASEBG:".length());
            PaperCard pc = StaticData.instance().getVariantCards().getCard(cardName);
            if (pc != null) {
                CardEdition ed = StaticData.instance().getEditions().get(pc.getEdition());
                if (ed != null) {
                    String setCode = ed.getScryfallCode();
                    String langCode = ed.getCardsLangCode();
                    downloadUrls.add("PLANECHASEBG:" + ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallDownloadUrl(pc, "", setCode, langCode, true));
                    FileUtil.ensureDirectoryExists(ForgeConstants.CACHE_PLANECHASE_PICS_DIR);
                    File destFile = new File(ForgeConstants.CACHE_PLANECHASE_PICS_DIR, getPlanechaseFilename(cardName));
                    if (destFile.exists())
                        return;

                    setupObserver(destFile.getAbsolutePath(), callback, downloadUrls);
                    return;
                }
            }
            return;
        }

        boolean useArtCrop = "Crop".equals(FModel.getPreferences().getPref(ForgePreferences.FPref.UI_CARD_ART_FORMAT));
        final String prefix = imageKey.substring(0, 2);
        File destFile = null;
        String face = "";
        if (prefix.equals(ImageKeys.CARD_PREFIX)) {
            PaperCard paperCard = ImageUtil.getPaperCardFromImageKey(imageKey);
            if (paperCard == null) {
                System.err.println("Paper card not found for: " + imageKey);
                return;
            }
            // Skip fetching if it's a custom user card.
            if (paperCard.getRules().isCustom()) {
                return;
            }
            // Skip fetching if artist info is not available for art crop
            if (useArtCrop && paperCard.getArtist().isEmpty())
                return;
            String imagePath = ImageUtil.getImageRelativePath(paperCard, "", true, false);
            final boolean hasSetLookup = ImageKeys.hasSetLookup(imagePath);
            if (imageKey.endsWith(ImageKeys.BACKFACE_POSTFIX)) {
                face = "back";
            } else if (imageKey.endsWith(ImageKeys.SPECFACE_W)) {
                face = "white";
            } else if (imageKey.endsWith(ImageKeys.SPECFACE_U)) {
                face = "blue";
            } else if (imageKey.endsWith(ImageKeys.SPECFACE_B)) {
                face = "black";
            } else if (imageKey.endsWith(ImageKeys.SPECFACE_R)) {
                face = "red";
            } else if (imageKey.endsWith(ImageKeys.SPECFACE_G)) {
                face = "green";
            }
            String filename;
            if (face.equals("back")) {
                filename = paperCard.getCardAltImageKey();
            } else if (!face.isEmpty()) {
                filename = ImageUtil.getImageKey(paperCard, face, true);
            } else {
                filename = paperCard.getCardImageKey();
            }
            if (useArtCrop) {
                filename = TextUtil.fastReplace(filename, ".full", ".artcrop");
            }

            boolean updateLink = false;
            if ("back".equals(face)) { // Seems getimage relative path don't process variants for back faces.
                try {
                    filename = TextUtil.fastReplace(filename, "1.full", imageKey.substring(imageKey.lastIndexOf('|') + 1, imageKey.indexOf('$')) + ".full");
                    updateLink = true;
                } catch (Exception e) {
                    filename = paperCard.getCardAltImageKey();
                }
            }
            destFile = new File(ForgeConstants.CACHE_CARD_PICS_DIR, filename + ".jpg");

            // Skip ftp if using art crop
            if (!useArtCrop) {
                // Move priority of ftp image here
                StringBuilder setDownload = new StringBuilder(ForgeConstants.URL_PIC_DOWNLOAD);
                if (!hasSetLookup) {
                    if (!updateLink) {
                        setDownload.append(ImageUtil.getDownloadUrl(paperCard, face));
                    } else {
                        String url = ImageUtil.getDownloadUrl(paperCard, face);
                        setDownload.append(TextUtil.fastReplace(url, "1.full", imageKey.substring(imageKey.lastIndexOf('|') + 1, imageKey.indexOf('$')) + ".full"));
                    }
                    downloadUrls.add(setDownload.toString());
                } else {
                    List<PaperCard> clones = StaticData.instance().getCommonCards().getAllCards(paperCard);
                    for (PaperCard pc : clones) {
                        if (clones.size() > 1) {//clones only
                            if (!paperCard.getEdition().equalsIgnoreCase(pc.getEdition())) {
                                downloadUrls.add(ForgeConstants.URL_PIC_DOWNLOAD + ImageUtil.getDownloadUrl(pc, face));
                            }
                        } else {// original from set
                            downloadUrls.add(ForgeConstants.URL_PIC_DOWNLOAD + ImageUtil.getDownloadUrl(pc, face));
                        }
                    }
                }
            }
            final String cardCollectorNumber = paperCard.getCollectorNumber();
 
            if (cardCollectorNumber.equals(IPaperCard.NO_COLLECTOR_NUMBER)) {
                if (!ImageKeys.missingCards.contains(filename)) {
                    System.out.println("Card " + paperCard.getName() + " does not have a collector number, skipping scryfall download.");
                    ImageKeys.missingCards.add(filename);
                }
                
                return;
            }

            this.getScryfallDownloadURL(paperCard, face, useArtCrop, hasSetLookup, filename, downloadUrls);
        } else if (ImageKeys.getTokenKey(ImageKeys.HIDDEN_CARD).equals(imageKey)) {
            // Extra logic for hidden card to not clog the other logic
            final String filename = "hidden.png";
            if (ImageKeys.missingCards.contains(filename))
                return;
            // Scryfall only as png version
            downloadUrls.add("https://cards.scryfall.io/back.png");
            ImageKeys.missingCards.add(filename);
            destFile = new File(ForgeConstants.CACHE_TOKEN_PICS_DIR, filename);
        } else if (prefix.equals(ImageKeys.TOKEN_PREFIX)) {
            String tmp = imageKey;
            if (tmp.endsWith(ImageKeys.BACKFACE_POSTFIX)) {
                face = "back";
                tmp = tmp.substring(0, tmp.length() - ImageKeys.BACKFACE_POSTFIX.length());
            }
            String[] tempdata = tmp.substring(2).split("\\|"); // We want to check the edition first.
            String tokenName = tempdata[0];
            String setCode = tempdata.length > 1 ? tempdata[1] : CardEdition.UNKNOWN_CODE;

            StringBuilder sb = new StringBuilder();
            if (tempdata.length > 1) {
                sb.append(setCode).append("/");
            }
            if (tempdata.length > 2) {
                sb.append(tempdata[2]).append("_");
            }
            sb.append(tokenName);
            if (tempdata.length <= 2 && !face.isEmpty()) {
                sb.append("_").append(face);
            }
            sb.append(".jpg");

            final String filename = sb.toString();
            destFile = new File(ForgeConstants.CACHE_TOKEN_PICS_DIR, filename);
            if (ImageKeys.missingCards.contains(filename)
                    || filename.equalsIgnoreCase("null.jpg")
                    || destFile.exists())
                return;

            // token-images.txt lets mods route specific tokens to hosted URLs.
            for (org.apache.commons.lang3.tuple.Pair<String, String> pair :
                    FileUtil.readNameUrlFile(ForgeConstants.IMAGE_LIST_TOKENS_FILE)) {
                if (filename.equalsIgnoreCase(pair.getLeft())) {
                    downloadUrls.add(pair.getRight());
                    break;
                }
            }

            if (tempdata.length < 2) {
                if (!"planechase".equals(tempdata[0]))
                    System.err.println("Token image key is malformed: " + imageKey);
                ImageKeys.missingCards.add(filename);
                return;
            }

            // Load the paper token from filename + edition
            CardEdition edition = StaticData.instance().getEditions().get(setCode);
            if (edition == null || edition.getType() == CardEdition.Type.CUSTOM_SET) {
                // Custom/unknown set (e.g. TDLS/Duelist): rely on the URL map above.
                if (downloadUrls.isEmpty()) return;
                ImageKeys.missingCards.add(filename);
                setupObserver(destFile.getAbsolutePath(), callback, downloadUrls);
                return;
            }
            // PaperToken pt = StaticData.instance().getAllTokens().getToken(tokenName, setCode);
            Collection<CardEdition.EditionEntry> allTokens = edition.getTokens().get(tokenName);

            if (tempdata.length > 2) {
                String tokenCode = edition.getTokensCode();
                String langCode = edition.getCardsLangCode();
                // Just assume the CNr from the token image is valid
                downloadUrls.add(ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallTokenDownloadUrl(tempdata[2], tokenCode, langCode, face));
            } else if (!allTokens.isEmpty()) {
                // This loop is going to try to download all the arts until it finds one
                // This is a bit wrong since it _should_ just be trying to get the one with the appropriate collector number
                // Since we don't have that for tokens, we'll just take the first one
                // Ideally we would have some mapping for generating card to determine which art indexed/collector number to try to fetch
                // Token art we're downloading and which location we're storing it in.
                // Once we're pulling from PaperTokens this section will change a bit
                Iterator<CardEdition.EditionEntry> it = allTokens.iterator();
                CardEdition.EditionEntry tis;
                while (it.hasNext()) {
                    tis = it.next();
                    String tokenCode = edition.getTokensCode();
                    String langCode = edition.getCardsLangCode();
                    if (tis.collectorNumber() == null || tis.collectorNumber().isEmpty()) {
                        continue;
                    }

                    downloadUrls.add(ForgeConstants.URL_PIC_SCRYFALL_DOWNLOAD + ImageUtil.getScryfallTokenDownloadUrl(tis.collectorNumber(), tokenCode, langCode, face));
                }
            }

            ImageKeys.missingCards.add(filename);
        }

        if (downloadUrls.isEmpty()) {
            System.err.println("No download URLs for: " + imageKey);
            if (destFile != null) {
                System.err.println("  You may put your own image in: " + destFile.getAbsolutePath());
            }
            return;
        }

        if (destFile.exists()) {
            // TODO: Figure out why this codepath gets reached.
            // Ideally, fetchImage() wouldn't be called if we already have the image.
            if (prefix.equals(ImageKeys.CARD_PREFIX)) {
                PaperCard paperCard = ImageUtil.getPaperCardFromImageKey(imageKey);
                if (paperCard != null)
                    paperCard.hasImage(true);
            }
            return;
        }

        if (prefix.equals(ImageKeys.CARD_PREFIX)) {
            pendingKeyByDest.put(destFile.getAbsolutePath(), imageKey);
        }
        setupObserver(destFile.getAbsolutePath(), callback, downloadUrls);
    }

    private void setupObserver(final String destPath, final Callback callback, final ArrayList<String> downloadUrls) {
        // Note: No synchronization is needed here because this is executed on
        // EDT thread (see assert on top) and so is the notification of observers.
        HashSet<Callback> observers = currentFetches.get(destPath);
        if (observers != null) {
            // Already in the queue, simply add the new observer.
            observers.add(callback);
            return;
        } else if (fetching.contains(destPath)) {
            // Already fetching, but somehow no observers?
            return;
        }

        observers = new HashSet<>();
        observers.add(callback);
        fetching.add(destPath);
        currentFetches.put(destPath, observers);

        final Runnable notifyObservers = () -> {
            FThreads.assertExecutedByEdt(true);

            for (Callback o : currentFetches.get(destPath)) {
                if (o != null)
                    o.onImageFetched();
            }
            currentFetches.remove(destPath);
        };
        try {
            ThreadUtil.getServicePool().submit(getDownloadTask(downloadUrls.toArray(new String[0]), destPath, notifyObservers));
        } catch (RejectedExecutionException re) {
            re.printStackTrace();
        }
    }

    protected abstract Runnable getDownloadTask(String[] toArray, String destPath, Runnable notifyObservers);

    public interface Callback {
        void onImageFetched();
    }
}
