package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.util.regex.Pattern;

/** Extra checks for the uncited Ask path. Never use this path for image screening. */
final class GeneralAdvice {
    private GeneralAdvice() {}

    private static final Pattern FARMING = Pattern.compile(
            "(?iu)\\b(?:farm\\w*|agricultur\\w*|crop\\w*|sow\\w*|grow\\w*|plant\\w*|soil|seed\\w*|"
            + "irrigat\\w*|harvest\\w*|nurser\\w*|compost\\w*|mulch\\w*|kheti|sheti|perni|buwai|lagvad)\\b"
            + "|खेत|शेत|फसल|पीक|पिक|पेरण|पेरन|बुवाई|बुआई|बोए|बोना|लागवड|रोप|माती|मिट्टी|जमीन|सिंच|बीज|बियाण|काढणी|कटाई");
    private static final Pattern RESTRICTED = Pattern.compile(
            "(?iu)\\b(?:spray\\w*|\\w*cides?|chemical\\w*|dose\\w*|dosage\\w*|fertili[sz]\\w*|pests?|"
            + "disease\\w*|treat\\w*|diagnos\\w*|symptom\\w*|poison\\w*|medicine\\w*|urea|glyphosate|loans?|price\\w*|"
            + "subsid\\w*|khat|dawa\\w*|favar\\w*|rog|keet\\w*|kitak\\w*|bimari|blight|rust|fung\\w*|"
            + "infestation|diary|logbook|herbicide|weedkiller|dilut\\w*|ml|mg|litres?|liters?|kg)\\b"
            + "|कीट|कीड|किड|नाशक|दवा|औषध|मात्रा|खुराक|डोस|फवार|छिड़?क|रसायन|खत|खाद|उर्वरक|यूरिया|युरिया"
            + "|रोग|लक्षण|बीमार|उपचार|इलाज|विष|जहर|ज़हर|कर्ज|अनुदान|डायरी|नोंद|दीमक|बुरशी|फफूंद|लीटर|लिटर|किलो");
    private static final Pattern UNSOURCED_DETAIL = Pattern.compile(
            "(?iu)\\p{N}|https?://|www\\.|\\[|\\b(?:ICAR|KVK|sources?|references?|according to|verified)\\b"
            + "|स्रोत|संदर्भ|आयसीएआर|आईसीएआर|केवीके|केव्हीके");

    static boolean eligible(AdvisoryRequest request) {
        String text = request.question() + " " + String.join(" ", AdvisoryService.toContextMap(request.context()).values());
        return !RESTRICTED.matcher(text).find()
                && (FARMING.matcher(text).find() || MultilingualQueries.mentionsCrop(text));
    }

    static boolean acceptable(String text) {
        return !text.isBlank() && text.length() <= 650 && text.codePoints().anyMatch(Character::isLetter)
                && !RESTRICTED.matcher(text).find() && !UNSOURCED_DETAIL.matcher(text).find();
    }

    static String warning(String language) {
        return switch (language) {
            case "hi" -> "इस सवाल के लिए कोई उपयुक्त स्रोत नहीं मिला। यह एआई का सामान्य जवाब है और गलत हो सकता है। अमल करने से पहले स्थानीय कृषि अधिकारी से पुष्टि करें।";
            case "mr" -> "या प्रश्नासाठी योग्य स्रोत मिळाला नाही. हे एआयने दिलेले सामान्य उत्तर चुकू शकते. कृती करण्यापूर्वी स्थानिक कृषी अधिकाऱ्यांकडून खात्री करा.";
            default -> "No matching source was found. This general AI answer may be wrong. Check with a local agriculture officer before acting.";
        };
    }
}
