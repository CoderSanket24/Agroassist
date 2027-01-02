package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Search-only translations. Keep the original question, quantities and context for answer generation. */
final class MultilingualQueries {
    private MultilingualQueries() {}

    private static final Map<String, String> CROPS = aliases(
            "rice|भात|भाताची|भाताचे|भाताच्या|धान|चावल|तांदूळ|bhat|bhaat|dhan|dhaan|chawal",
            "onion|कांदा|कांदे|प्याज|प्याज़|kanda|kaanda|pyaj|pyaz|pyaaz",
            "soybean|सोयाबीन|सोयाबिन|सोयाबीनचे|सोया|soyabin|soyabeen",
            "sugarcane|ऊस|उस|गन्ना|oos|uus|ganna",
            "tomato|टमाटर|टोमॅटो|टोमेटो|tamatar",
            "potato|बटाटा|आलू|batata|aloo",
            "cotton|कापूस|कपास|kapus|kapas",
            "maize|मका|मक्का|maka|makka",
            "wheat|गहू|गव्हाची|गव्हाचे|गव्हाच्या|गेहूँ|गेहूं|गेहू|gahu|gavhachi|gehu|gehun",
            "gram|हरभरा|चना|harbhara|chana",
            "groundnut|भुईमूग|मूंगफली|bhuimug|mungfali",
            "sorghum|ज्वारी|ज्वार|jowar|jwari",
            "pearl millet|बाजरी|बाजरा|bajra",
            "grape|द्राक्ष|अंगूर|draksha|angur",
            "apple|सफरचंद|सेब|safarchand|seb",
            "chilli|मिरची|मिर्च|mirchi|mirch",
            "banana|केळी|केळे|केला|keli|kela", "mango|आंबा|आम|amba|aamba|aam",
            "blueberry|ब्लूबेरी", "cauliflower|फूलगोभी|फुलकोबी", "cherry|चेरी",
            "orange|संतरा|संत्रे", "peach|आड़ू|पीच", "pepper|शिमला मिर्च|ढोबळी मिरची",
            "radish|मूली|मुळा", "raspberry|रास्पबेरी", "squash|स्क्वैश|स्क्वॅश", "strawberry|स्ट्रॉबेरी",
            "kiwifruit|कीवी|किवी|kivi");
    private static final Map<String, String> STAGES = aliases(
            "nursery|रोपवाटिका|नर्सरी|ropvatika|ropwatika",
            "sowing|पेरणी|पेरनी|बुवाई|बुआई|perni|buwai|buai",
            "transplanting|रोपाई|लावणी|पुनर्लागवड|lavani|lavni|ropai",
            "vegetative|शाकीय वाढ|वानस्पतिक वृद्धि|shakiy vadh",
            "flowering|फुलोरा|फूल आना|फूल|phulora",
            "fruiting|फळधारणा|फल लगना|phaldharana",
            "harvest|काढणी|कटाई|kadhani|katai");
    private static final Map<String, String> SEASONS = aliases(
            "kharif|खरीप|खरीफ|पावसाळा|पावसाळी|बरसात|मानसून|kharip|pavsala|pavsaala",
            "rabi|रबी|रब्बी|हिवाळा|सर्दी|rabbi|hiwala",
            "zaid|उन्हाळा|उन्हाळी|गर्मी|जायद|ज़ायद|unhala");
    private static final Map<String, String> DISTRICTS = aliases(
            "Raigad|रायगड|रायगढ़|रायगढ|raigarh", "Pune|पुणे|पुणे जिला|पूना",
            "Nashik|नाशिक|नासिक|nasik", "Satara|सातारा|सतारा",
            "Kolhapur|कोल्हापूर|कोल्हापुर", "Ratnagiri|रत्नागिरी", "Sindhudurg|सिंधुदुर्ग",
            "Jalgaon|जळगाव|जलगाँव|जलगांव", "Dhule|धुळे|धुले", "Nandurbar|नंदुरबार|नंदूरबार",
            "Mumbai|मुंबई", "Mumbai Suburban|मुंबई उपनगर", "Thane|ठाणे|ठाणे जिला", "Palghar|पालघर",
            "Ahmednagar|अहमदनगर", "Nagpur|नागपूर|नागपुर", "Sangli|सांगली", "Solapur|सोलापूर|सोलापुर");
    private static final Map<String, String> TERMS = aliases(
            "irrigation|सिंचाई|सिंचन|sinchan|sinchai", "drip|ठिबक|ठिबकचे|टपक|thibak|thibakche",
            "soil|माती|मातीचा|मिट्टी|mati|maticha|mitti", "soil type|जमीन|जमिनीची|jamin",
            "nitrogen|नत्र|नत्राचा|नाइट्रोजन|natra|natracha", "fertilizer|खत|उर्वरक|खाद|khat",
            "disease|रोग|बीमारी|rog|bimari", "pest|कीड|कीट|keed|keet",
            "rain|पाऊस|बारिश|पावसानंतर|paus|barish", "seed|बीज|बियाणे|biyane|beej",
            "spacing|अंतर|दूरी|antar|doori", "depth|खोल|खोलवर|गहराई|kholvar|gehrai",
            "seedlings|रोपे|पौध|ropey|paudh", "sowing|पेरावी|पेरावे|बोना|बोएं|बोएँ|peravi|perave",
            "cultivation|खेती|शेती|लागवड|sheti|kheti|lagvad");

    // These concepts affect Atlas topic filters, so they must be present even on the first pass.
    private static final Pattern SOIL = Pattern.compile(
            "मृदा (?:स्वास्थ्य कार्ड|आरोग्य (?:पत्रिक|कार्ड))|(?:माती|मृदा|मिट्टी)(?:चा|ची| का| की)? "
            + "(?:परीक्षण|तपासणी|जांच|जाँच|नमुना|नमूना)|mruda arogya (?:patrik|card)|mati parikshan|mitti ki jaanch");
    private static final Pattern DRY = Pattern.compile(
            "पावसाचा खंड|पाऊस नाही|पाऊस पडला नाही|बारिश नहीं|सूखा|दुष्काळ|पाणीटंचाई|"
            + "pavsacha khand|paus nahi|barish nahi|dushkal");
    private static final Pattern TOKENS = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern TIMING = Pattern.compile(
            "\\b(when|dates?|timing|start|kadhi|kevha|kab|suru|shuru|vel)\\b|कब|कधी|केव्हा|वेळ|कालावधी|समय|सुरू|शुरू");
    private static final Pattern NURSERY = Pattern.compile("nurser|rop[wv]atika|रोपवाटिक|नर्सरी");
    private static final Pattern CULTIVATION = Pattern.compile(
            "\\b(sow\\w*|plant\\w*|farm\\w*|grow\\w*|cultivat\\w*|kheti|sheti|perni|buwai|lagvad)\\b"
            + "|खेती|शेती|पेरण|पेरन|बुवाई|बुआई|बोना|बोए|लागवड");
    private static final Pattern OTHER_TASK = Pattern.compile(
            "water|irrigat|drain|transplant|spacing|drought|pest|diseas|fung|rust|rot\\b|dry spell|seedling|spray|"
            + "पाणी|पानी|सिंच|निचरा|निकास|रोपाई|लावणी|अंतर|रोग|कीट|कीड|बीमारी|फवार|छिड़|sincha|sinch|lavni|rog\\b");

    // Topic tags distinguish nursery sowing from later steps that can rank higher in Romanized queries.
    // Preserve the raw similarities and leave multi-task, dry-spell and soil questions alone.
    static List<RetrievedChunk> focus(AdvisoryRequest request, List<RetrievedChunk> relevant) {
        String question = key(request.question());
        if (!TIMING.matcher(question).find() || OTHER_TASK.matcher(question).find()
                || DRY.matcher(question).find() || SOIL.matcher(question).find()) return relevant;
        if (NURSERY.matcher(question).find() && !question.contains("soil") && !question.contains("माती")
                && !question.contains("मिट्टी")) {
            var sowing = relevant.stream().filter(hit -> hit.topics().contains("nursery")
                    && hit.topics().contains("sowing")).toList();
            if (!sowing.isEmpty()) return sowing;
        }
        if (CULTIVATION.matcher(question).find()) {
            return relevant.stream().filter(hit -> !hit.topics().contains("plant-pathology")
                    || hit.topics().contains("sowing") || hit.topics().contains("planting")).toList();
        }
        return relevant;
    }

    private static Set<String> crops(String text) {
        var crops = new LinkedHashSet<String>();
        for (String word : TOKENS.split(key(text))) {
            if (word.equals("उस") || word.equals("आम") || word.equals("us") || word.equals("aam")) continue;
            if (CROPS.containsKey(word)) crops.add(CROPS.get(word));
            else if (CROPS.containsValue(word)) crops.add(word);
        }
        return crops;
    }

    static boolean mentionsCrop(String text) {
        return !crops(text).isEmpty();
    }

    static List<RetrievedChunk> retrieve(AdvisoryRequest request, AdvisorySearch search, double minimumScore) {
        var context = canonical(request.context());
        String text = key(request.question());
        if ((context == null || context.crop() == null || context.crop().isBlank())
                && TIMING.matcher(text).find() && CULTIVATION.matcher(text).find()
                && !OTHER_TASK.matcher(text).find()) {
            var named = crops(text);
            if (named.size() == 1) {
                String crop = named.iterator().next();
                context = context == null ? new AdvisoryContext(crop, null, null, null)
                        : new AdvisoryContext(crop, context.growthStage(), context.season(), context.district());
            }
        }
        String direct = request.question();
        if (SOIL.matcher(text).find()) direct += " soil health card";
        if (DRY.matcher(text).find()) direct += " dry spell";
        var first = search.search(new AdvisoryRequest(direct, request.language(), context));
        double best = bestScore(first);
        if (best >= Math.max(0.75, minimumScore)) return first;

        var hints = new LinkedHashSet<String>();
        for (String token : TOKENS.split(text)) {
            String hint = TERMS.getOrDefault(token, STAGES.getOrDefault(token, CROPS.get(token)));
            if (hint != null && !token.equals("उस") && !token.equals("आम")) hints.add(hint);
        }
        if (hints.isEmpty()) return first;
        var retry = new AdvisoryRequest(direct + " " + String.join(" ", hints), request.language(), context);
        try {
            var expanded = search.search(retry);
            return bestScore(expanded) > best ? expanded : first;
        } catch (org.springframework.web.server.ResponseStatusException failure) {
            if (best < minimumScore || !failure.getStatusCode().is5xxServerError()) throw failure;
            return first;
        }
    }

    private static double bestScore(List<RetrievedChunk> chunks) {
        return chunks.stream().mapToDouble(RetrievedChunk::score).max().orElse(-1);
    }

    private static AdvisoryContext canonical(AdvisoryContext c) {
        if (c == null) return null;
        return new AdvisoryContext(lookup(CROPS, c.crop()), lookup(STAGES, c.growthStage()),
                lookup(SEASONS, c.season()), lookup(DISTRICTS, c.district()));
    }

    private static String lookup(Map<String, String> aliases, String value) {
        return value == null ? null : aliases.getOrDefault(key(value), value);
    }

    private static String key(String value) {
        return Normalizer.normalize(value.strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFC)
                .replaceAll("\\s+", " ");
    }

    private static Map<String, String> aliases(String... groups) {
        var result = new HashMap<String, String>();
        for (String group : groups) {
            String[] fields = group.split("\\|");
            for (int i = 1; i < fields.length; i++) result.put(key(fields[i]), fields[0]);
        }
        return Map.copyOf(result);
    }
}
