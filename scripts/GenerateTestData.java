import com.example.cacher.exception.ProxyException;
import com.example.cacher.service.PatternExpression;
import com.example.cacher.service.RequestPatternKey;
import tools.jackson.databind.json.JsonMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;

/** ./gradlew seedTestData -PtestService=GIB|MERSIS */
public class GenerateTestData {
    record CacheScope(long usageId, String key) {}
    record ResponseRule(PatternExpression expression, List<List<String>> allowedValues) {}
    record ExpectedResponse(CacheScope scope, List<ResponseRule> rules) {
        boolean shouldCache(String content) {
            if (scope == null) return false;
            var body = MAPPER.readTree(content);
            for (var rule : rules) {
                var actual = rule.expression().values(body, false);
                if (!rule.allowedValues().isEmpty() && !rule.allowedValues().contains(actual)) return false;
            }
            return true;
        }
    }
    record LoggedRequest(long id, Long cacheId) {}
    static final JsonMapper MAPPER = new JsonMapper();
    record Sample(String user, String name, String reference, String service) {
        Sample(String user, String name, String reference) { this(user,name,reference,"MERSIS"); }
        String json() {
            if (service.equals("GIB")) return "{\"kullaniciKodu\":\"222\",\"KullaniciAdiSoyadi\":\"Ali Yöre\",\"kimlikNo\":\""+reference+"\",\"kimlikTipi\":6}";
            return "{\"kullaniciAdi\":\""+user+"\",\"kullaniciAdiSoyadi\":\""+name+"\",\"detayReferansNo\":\""+reference+"\"}"; }
    }
    static List<Sample> samples() {
        var result=new ArrayList<Sample>();
        for(int i=0;i<100;i++) {
            // Each reference belongs to one distinct user/name pair across every client.
            String suffix=i==0?"":Integer.toString(i+1);
            result.add(new Sample("Ali"+suffix,"Veli"+suffix,Long.toString(202603041234L+i)));
        }
        return result;
    }
    static List<Sample> samples(String service, int size) {
        if (!service.equals("GIB") && !service.equals("MERSIS")) throw new IllegalArgumentException("Service must be GIB or MERSIS");
        if (size < 1 || size > 10000) throw new IllegalArgumentException("Sample count must be 1..10000");
        if (service.equals("MERSIS")) {
            if (size != 100) throw new IllegalArgumentException("MERSIS uses 100 sample bodies");
            return samples();
        }
        var result = new ArrayList<Sample>();
        for (int i=0;i<size;i++) result.add(new Sample("222", "Ali Yöre", Long.toString(12300098706L+i), "GIB"));
        return result;
    }
    static String csv(String value) { return "\""+value.replace("\"","\"\"")+"\""; }
    static String env(String name,String fallback) { return System.getenv().getOrDefault(name,fallback); }
    static String path(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8).replace("+","%20"); }
    public static void main(String[] args) throws Exception {
        boolean send=false, selfTest=false;
        String service="MERSIS";
        int count=2000, sampleCount=100;
        List<String> explicitClients=null;
        for(int i=0;i<args.length;i++) {
            switch(args[i]) {
                case "--send" -> send=true;
                case "--self-test" -> selfTest=true;
                case "--service" -> service=args[++i];
                case "--count" -> count=Integer.parseInt(args[++i]);
                case "--samples" -> sampleCount=Integer.parseInt(args[++i]);
                case "--clients" -> explicitClients=Arrays.asList(args[++i].split(","));
                default -> throw new IllegalArgumentException("Options: --send --service GIB|MERSIS --count 2000 --samples 100 --clients ERP,CRM,PORTAL --self-test");
            }
        }
        service=service.trim().toUpperCase(Locale.ROOT);
        var samples=samples(service,sampleCount);
        if(selfTest) {
            samples=samples();
            if(samples.size()!=100 || samples.stream().map(Sample::json).distinct().count()!=100
                || samples.stream().map(Sample::reference).distinct().count()!=100
                || samples.stream().map(Sample::user).distinct().count()!=100
                || samples.stream().map(Sample::name).distinct().count()!=100)
                throw new AssertionError("Every reference must have a distinct user and name");
            for(int clients:List.of(1,3,7)) {
                var coverage=new HashSet<String>();
                for(int i=0;i<100*clients;i++) coverage.add((i%clients)+":"+samples.get((i/clients)%100).json());
                if(coverage.size()!=100*clients) throw new AssertionError("Incomplete client coverage");
            }
            var gib=samples("GIB",100);
            if(gib.stream().map(Sample::json).distinct().count()!=100 || gib.stream().anyMatch(v -> !v.reference().matches("[0-9]{11}")
                || !v.json().contains("\"kimlikTipi\":6") || v.json().contains("detayReferansNo")))
                throw new AssertionError("GIB requires unique 11-digit identities and GIB request fields");
            for (int clients : List.of(1,3,7)) {
                var coverage=new HashSet<String>();
                for(int i=0;i<100*clients;i++) coverage.add((i%clients)+":"+gib.get((i/clients)%100).json());
                if(coverage.size()!=100*clients) throw new AssertionError("Incomplete GIB client coverage");
            }
            if(samples("GIB",50).size()!=50) throw new AssertionError("GIB sample count ignored");
            testPatternKeys();
            System.out.println("GIB and MERSIS: pattern-based keys, unique bodies and complete client coverage verified."); return;
        }
        if(service.isBlank()) throw new IllegalArgumentException("Service code is required");
        try(Connection db=explicitClients==null || send ? DriverManager.getConnection(
                env("CACHER_TEST_DB_URL","jdbc:sqlserver://localhost:1433;databaseName=cacher;encrypt=true;trustServerCertificate=true"),
                env("CACHER_TEST_DB_USERNAME","sa"),env("CACHER_TEST_DB_PASSWORD","Cacher123!")) : null) {
            List<String> clients=explicitClients==null ? clientsForService(db,service) : new ArrayList<>(explicitClients);
            if(clients.isEmpty() || clients.stream().anyMatch(c->c==null || c.isBlank()) || new HashSet<>(clients).size()!=clients.size())
                throw new IllegalStateException("Client codes must be present and unique");
            if(count<samples.size()*clients.size()) throw new IllegalArgumentException("--count must be at least "+samples.size()*clients.size()+" to cover every body for every client");
            var expectations = send ? expectedResponses(db, clients, service, samples) : Map.<String,Map<String,ExpectedResponse>>of();
            Path directory=Path.of("docs","test-requests");Files.createDirectories(directory);
            Path requests=directory.resolve("requests-"+service+".csv");
            String header="sequence,clientCode,serviceCode,scenario,requestContent";
            try(var writer=Files.newBufferedWriter(requests,StandardCharsets.UTF_8)) {
                writer.write(header+"\n");
                for(int i=0;i<count;i++) writer.write(row(i,clients,service,samples)+"\n");
            }
            System.out.println("Generated "+count+" requests for "+clients+", service="+service+", unique bodies="+samples.size()+": "+requests);
            if(!send) return;
            String base=env("CACHER_TEST_BASE_URL","http://localhost:8080");
            Path results=directory.resolve("results-"+service+"-"+java.time.Instant.now().toString().replace(':','-')+".csv");
            Map<CacheScope,Long> idsByKey=new HashMap<>();Map<Long,CacheScope> keysById=new HashMap<>();
            long lastLogId = lastLogId(db);
            int hits=0, misses=0, uncached=0;
            try(var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                var writer=Files.newBufferedWriter(results,StandardCharsets.UTF_8)) {
                writer.write(header+",httpStatus,cache,responseCacheId\n");
                for(int i=0;i<count;i++) {
                    String client=clients.get(i%clients.size());String body=samples.get((i/clients.size())%samples.size()).json();
                    var request=HttpRequest.newBuilder(URI.create(base+"/api/v1/service-calls/"+path(client)+"/"+path(service)))
                        .timeout(Duration.ofSeconds(30)).header("Content-Type","application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8)).build();
                    // No retry: a failed request may already have committed a request_log row.
                    HttpResponse<String> response;
                    try { response=http.send(request,HttpResponse.BodyHandlers.ofString()); }
                    catch (java.io.IOException ex) {
                        throw new IllegalStateException("Backend çağrısı tamamlanamadı: "+base+". Backend ve mock servislerin çalıştığını kontrol edin. Otomatik tekrar yapılmadı; önceki çağrılar kaydedilmiş olabilir. Sonuç dosyası: "+results,ex);
                    }
                    String cache=response.headers().firstValue("X-Cache").orElse("UNKNOWN");
                    var log = latestLog(db, client, service, body, lastLogId);
                    Long id = log == null ? null : log.cacheId();
                    writer.write(row(i,clients,service,samples)+","+response.statusCode()+","+cache+","+(id==null?"":id)+"\n");
                    writer.flush();
                    String context = "İstek " + (i+1) + " (" + client + " / " + service + "). Sonuç dosyası: " + results;
                    if (response.statusCode()!=200 || !Set.of("HIT", "MISS").contains(cache)) {
                        throw new IllegalStateException(context + ". HTTP=" + response.statusCode() + ", X-Cache=" + cache
                                + ". Backend ve mock servis kayıtlarını kontrol edin.");
                    }
                    if (log == null) throw new IllegalStateException(context + ". Yeni request_log kaydı bulunamadı.");
                    lastLogId = log.id();
                    var expectation = expectations.get(client).get(body);
                    if (expectation.shouldCache(response.body())) {
                        if (id == null) throw new IllegalStateException(context + ". Beklenen response_cache bağlantısı bulunamadı.");
                        CacheScope scope = expectation.scope();
                        verifyResponseContent(db, id, response.body(), scope, service);
                        Long previous = idsByKey.putIfAbsent(scope, id);
                        CacheScope previousKey = keysById.putIfAbsent(id, scope);
                        if ((previous != null && !previous.equals(id)) || (previousKey != null && !previousKey.equals(scope))) {
                            throw new IllegalStateException(context + ". Cache ID, service_usage_id ve anahtar ayrımı beklenenden farklı.");
                        }
                        if (cache.equals("HIT")) hits++; else misses++;
                    } else {
                        if (id != null || !cache.equals("MISS")) {
                            throw new IllegalStateException(context + ". Şablonlara göre bu isteğin cache kullanmaması gerekiyor.");
                        }
                        uncached++;
                    }
                    if ((i+1)%200==0) System.out.println((i+1)+"/"+count+" HIT="+hits+" MISS="+misses+" LOG_ONLY="+uncached);
                }
            }
            System.out.println(service + ": " + count + " request_log, " + idsByKey.size()
                    + " farklı response_cache ID doğrulandı. HIT=" + hits + " MISS=" + misses
                    + " LOG_ONLY=" + uncached + ". Sonuç dosyası: " + results);
        }
    }
    static String row(int i,List<String> clients,String service,List<Sample> samples) {
        int scenario=(i/clients.size())%samples.size();
        return (i+1)+","+csv(clients.get(i%clients.size()))+","+csv(service)+","+(scenario+1)+","+csv(samples.get(scenario).json());
    }
    static List<String> clientsForService(Connection db,String service) throws SQLException {
        var clients=new ArrayList<String>();
        var skipped=new ArrayList<String>();
        // A client definition alone does not authorize/use every external service.
        // Match the runtime's effective/end-date rules, without inventing usage rows.
        try(var query=db.prepareStatement("""
                SELECT c.code, CASE WHEN EXISTS (
                    SELECT 1 FROM service_usage u JOIN external_service e ON e.id=u.external_service_id
                    WHERE u.client_system_id=c.id AND e.code=?
                      AND (u.effective_date IS NULL OR u.effective_date<=SYSUTCDATETIME())
                      AND (u.end_date IS NULL OR u.end_date>SYSUTCDATETIME())
                ) THEN 1 ELSE 0 END AS available
                FROM client_system c ORDER BY c.code
                """)) {
            query.setString(1,service);
            try(var rows=query.executeQuery()) {
                while(rows.next()) (rows.getBoolean(2)?clients:skipped).add(rows.getString(1));
            }
        }
        if(!skipped.isEmpty()) System.out.println(service+" için geçerli Bayatlama tanımı olmadığından atlanan client'lar: "+skipped);
        if(clients.isEmpty()) throw new IllegalStateException(service+" için geçerli service_usage (Bayatlama) tanımı bulunan client yok. Önce Wizard veya Bayatlama ekranından tanım yapın.");
        return clients;
    }
    static Map<String,Map<String,ExpectedResponse>> expectedResponses(
            Connection db, List<String> clients, String service, List<Sample> samples) throws SQLException {
        var expected = new LinkedHashMap<String,Map<String,ExpectedResponse>>();
        var errors = new ArrayList<String>();
        // Check the configuration before any calls to the selected service.
        for (String client : clients) {
            try {
                var responses = expectedClientResponses(db, client, service, samples);
                expected.put(client, responses);
                long logOnly = responses.values().stream().filter(v -> v.scope() == null).count();
                if (logOnly > 0) System.out.println(client + " / " + service + ": " + logOnly
                        + " örnek, eksik şablon veya uyuşmayan istek alanları nedeniyle yalnızca request_log oluşturacak.");
            } catch (IllegalStateException | ProxyException ex) {
                errors.add(client + " / " + service + ": " + ex.getMessage());
            }
        }
        if (!errors.isEmpty()) throw new IllegalStateException("Geçersiz test tanımları. Hiçbir servis çağrısı yapılmadı:\n- "
                + String.join("\n- ", errors));
        long keyCount = expected.values().stream().flatMap(values -> values.values().stream())
                .map(ExpectedResponse::scope).filter(Objects::nonNull).distinct().count();
        System.out.println("Cache için uygun farklı service_usage_id/cache_key çifti: " + keyCount);
        return expected;
    }

    static Map<String,ExpectedResponse> expectedClientResponses(
            Connection db, String client, String service, List<Sample> samples) throws SQLException {
        long usageId;
        long ttl;
        try (var query = db.prepareStatement("""
                SELECT u.id, u.retention_interval_duration
                FROM service_usage u JOIN client_system c ON c.id=u.client_system_id
                JOIN external_service e ON e.id=u.external_service_id
                WHERE c.code=? AND e.code=?
                  AND (u.effective_date IS NULL OR u.effective_date<=SYSUTCDATETIME())
                  AND (u.end_date IS NULL OR u.end_date>SYSUTCDATETIME())
                """)) {
            query.setString(1, client);
            query.setString(2, service);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) throw new IllegalStateException("Geçerli Bayatlama tanımı bulunamadı.");
                usageId = rows.getLong(1);
                ttl = rows.getLong(2);
                if (rows.next()) throw new IllegalStateException("Birden fazla geçerli Bayatlama tanımı var.");
            }
        }
        var requests = new ArrayList<PatternRow>();
        var responses = new ArrayList<PatternRow>();
        try (var query = db.prepareStatement("""
                SELECT p.id, p.item_path, p.pattern_order, 0 AS response_pattern
                FROM request_key_pattern p JOIN cache_definition d ON d.id=p.cache_definition_id
                WHERE d.service_usage_id=?
                UNION ALL
                SELECT p.id, p.item_path, p.pattern_order, 1 AS response_pattern
                FROM response_key_pattern p JOIN cache_definition d ON d.id=p.cache_definition_id
                WHERE d.service_usage_id=?
                ORDER BY response_pattern, id
                """)) {
            query.setLong(1, usageId);
            query.setLong(2, usageId);
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    var row = new PatternRow(rows.getLong(1), rows.getNString(2), rows.getObject(3, Integer.class));
                    (rows.getBoolean(4) ? responses : requests).add(row);
                }
            }
        }
        var expected = new LinkedHashMap<String,ExpectedResponse>();
        if (requests.isEmpty() || responses.isEmpty()) {
            for (var sample : samples) expected.put(sample.json(), new ExpectedResponse(null, List.of()));
            return expected;
        }
        var expressions = requests.stream().map(PatternRow::compile).toList();
        var rules = new ArrayList<ResponseRule>();
        try (var query = db.prepareStatement("SELECT item_path_value FROM response_item_path_value WHERE response_key_pattern=? ORDER BY id")) {
            for (var response : responses) {
                var expression = response.compile();
                var allowed = new ArrayList<List<String>>();
                query.setLong(1, response.id());
                try (var rows = query.executeQuery()) {
                    while (rows.next()) allowed.add(expression.expectedValues(rows.getNString(1)));
                }
                rules.add(new ResponseRule(expression, List.copyOf(allowed)));
            }
        }
        var compiledRules = List.copyOf(rules);
        for (var sample : samples) {
            String body = sample.json();
            CacheScope scope;
            try {
                scope = new CacheScope(usageId, RequestPatternKey.generate(expressions, MAPPER.readTree(body)));
            } catch (ProxyException ex) {
                if (!ex.getCode().equals("REQUEST_PATTERN_MISMATCH")) throw ex;
                scope = null;
            }
            if (scope != null && ttl <= 0) throw new IllegalStateException("Cache süresi pozitif olmalı.");
            expected.put(body, new ExpectedResponse(scope, compiledRules));
        }
        return expected;
    }

    record PatternRow(long id, String path, Integer order) {
        PatternExpression compile() { return PatternExpression.compile(path, order); }
    }

    static void testPatternKeys() {
        var gib=MAPPER.readTree(samples("GIB",100).getFirst().json());
        var mersis=MAPPER.readTree(samples().getFirst().json());
        if(!RequestPatternKey.generate(List.of(PatternExpression.compile("kimlikTipi + kimlikNo",1)),gib).equals("6|12300098706")) throw new AssertionError("Ordered GIB key differs");
        if(!RequestPatternKey.generate(List.of(PatternExpression.compile("kullaniciAdi + detayReferansNo",1)),mersis).equals("Ali|202603041234")) throw new AssertionError("MERSIS key differs");
        var unordered=List.of(PatternExpression.compile("kimlikTipi + kimlikNo",0));
        if(!RequestPatternKey.generate(unordered,gib).equals(RequestPatternKey.generate(List.of(PatternExpression.compile("kimlikNo + kimlikTipi",0)),gib))) throw new AssertionError("Unordered paths differ");
        var selected=List.of(PatternExpression.compile("kimlikTipi",1));
        if(!RequestPatternKey.generate(selected,gib).equals(RequestPatternKey.generate(selected,MAPPER.readTree(samples("GIB",100).get(1).json())))) throw new AssertionError("Non-pattern fields must not change the key");
        var multiple=List.of(PatternExpression.compile("kimlikTipi",1),PatternExpression.compile("kimlikNo",1));
        if(!RequestPatternKey.generate(multiple,gib).equals("12300098706|6")) throw new AssertionError("Multiple pattern order differs");
        for(String body:List.of("{}","{\"kimlikTipi\":null}","{\"kimlikTipi\":{}}","{\"kimlikTipi\":\"a|b\"}")) {
            try { RequestPatternKey.generate(selected,MAPPER.readTree(body)); throw new AssertionError("Invalid body accepted"); }
            catch(com.example.cacher.exception.ProxyException expected) { }
        }
    }
    static void verifyResponseContent(Connection db,long id,String response,CacheScope scope,String service) throws SQLException {
        try(var query=db.prepareStatement("SELECT r.response_content,r.cache_key,e.code,r.service_usage_id FROM response_cache r JOIN service_usage u ON u.id=r.service_usage_id JOIN external_service e ON e.id=u.external_service_id WHERE r.id=?")) {
            query.setLong(1,id);
            try(var rows=query.executeQuery()) {
                if(!rows.next() || response.isBlank() || !response.equals(rows.getNString(1)))
                    throw new IllegalStateException("Response content is missing or differs from HTTP response for cache "+id);
                if(!scope.key().equals(rows.getNString(2)) || !service.equals(rows.getString(3)) || scope.usageId()!=rows.getLong(4))
                    throw new IllegalStateException("Stored cache key, service or usage differs from request_key_pattern for cache "+id+". Restart the backend with the current code and check pattern definitions.");
            }
        }
    }
    static long lastLogId(Connection db) throws SQLException {
        try (var statement = db.createStatement();
             var rows = statement.executeQuery("SELECT COALESCE(MAX(id), 0) FROM request_log")) {
            rows.next();
            return rows.getLong(1);
        }
    }

    static LoggedRequest latestLog(Connection db, String client, String service, String body, long afterId) throws SQLException {
        try (var query = db.prepareStatement("""
                SELECT TOP (1) id, response_cache_id FROM request_log
                WHERE client_system_code=? AND external_service_code=? AND request_content=? AND id>?
                ORDER BY query_date DESC,id DESC
                """)) {
            query.setString(1, client);
            query.setString(2, service);
            query.setNString(3, body);
            query.setLong(4, afterId);
            try (var rows = query.executeQuery()) {
                return rows.next() ? new LoggedRequest(rows.getLong(1), rows.getObject(2, Long.class)) : null;
            }
        }
    }
}
