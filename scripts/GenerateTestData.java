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

/** ./gradlew generateTestData [-PsendTestData=true] [-PtestService=MERSIS] */
public class GenerateTestData {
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
            List<String> clients=new ArrayList<>();
            if(explicitClients!=null) clients.addAll(explicitClients);
            else try(var statement=db.createStatement();var rows=statement.executeQuery("SELECT code FROM client_system ORDER BY code")) {
                while(rows.next()) clients.add(rows.getString(1));
            }
            if(clients.isEmpty() || clients.stream().anyMatch(c->c==null || c.isBlank()) || new HashSet<>(clients).size()!=clients.size())
                throw new IllegalStateException("Client codes must be present and unique");
            if(count<samples.size()*clients.size()) throw new IllegalArgumentException("--count must be at least "+samples.size()*clients.size()+" to cover every body for every client");
            Map<String,Map<String,String>> expectedKeys=send ? expectedKeys(db,clients,service,samples) : Map.of();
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
            Map<String,Long> idsByKey=new HashMap<>();Map<Long,String> keysById=new HashMap<>();
            int hits=0,misses=0;
            try(var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                var writer=Files.newBufferedWriter(results,StandardCharsets.UTF_8)) {
                writer.write(header+",httpStatus,cache,responseCacheId\n");
                for(int i=0;i<count;i++) {
                    String client=clients.get(i%clients.size());String body=samples.get((i/clients.size())%samples.size()).json();
                    var request=HttpRequest.newBuilder(URI.create(base+"/api/v1/service-calls/"+path(client)+"/"+path(service)))
                        .timeout(Duration.ofSeconds(30)).header("Content-Type","application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body,StandardCharsets.UTF_8)).build();
                    // No retry: a failed request may already have committed a request_log row.
                    var response=http.send(request,HttpResponse.BodyHandlers.ofString());
                    String cache=response.headers().firstValue("X-Cache").orElse("UNKNOWN");
                    Long id=latestCacheId(db,client,service,body);
                    String expectedKey=expectedKeys.get(client).get(body);
                    if(id!=null && response.statusCode()==200) verifyResponseContent(db,id,response.body(),expectedKey,service);
                    writer.write(row(i,clients,service,samples)+","+response.statusCode()+","+cache+","+(id==null?"":id)+"\n");writer.flush();
                    if(response.statusCode()!=200 || !(cache.equals("HIT") || cache.equals("MISS")) || id==null)
                        throw new IllegalStateException("Request "+(i+1)+" failed; see "+results);
                    Long previous=idsByKey.putIfAbsent(expectedKey,id);String previousKey=keysById.putIfAbsent(id,expectedKey);
                    if((previous!=null && !previous.equals(id)) || (previousKey!=null && !previousKey.equals(expectedKey)))
                        throw new IllegalStateException("Cache ID sharing mismatch at request "+(i+1)+"; see "+results);
                    if(cache.equals("HIT")) hits++;else misses++;
                    if((i+1)%200==0) System.out.println((i+1)+"/"+count+" HIT="+hits+" MISS="+misses);
                }
            }
            System.out.println("Verified "+idsByKey.size()+" distinct response_cache IDs; results: "+results);
        }
    }
    static String row(int i,List<String> clients,String service,List<Sample> samples) {
        int scenario=(i/clients.size())%samples.size();
        return (i+1)+","+csv(clients.get(i%clients.size()))+","+csv(service)+","+(scenario+1)+","+csv(samples.get(scenario).json());
    }
    static Map<String,Map<String,String>> expectedKeys(Connection db,List<String> clients,String service,List<Sample> samples) throws SQLException {
        var expected=new LinkedHashMap<String,Map<String,String>>();
        // Preflight every client/body before the first potentially paid service call.
        for(String client:clients) {
            long usageId;
            try(var query=db.prepareStatement("SELECT u.id,u.retention_interval_duration FROM service_usage u JOIN client_system c ON c.id=u.client_system_id JOIN external_service e ON e.id=u.external_service_id WHERE c.code=? AND e.code=? AND (u.effective_date IS NULL OR u.effective_date<=SYSUTCDATETIME()) AND (u.end_date IS NULL OR u.end_date>SYSUTCDATETIME())")) {
                query.setString(1,client);query.setString(2,service);
                try(var rows=query.executeQuery()) {
                    if(!rows.next()) throw new IllegalStateException("Missing active service_usage: "+client+" / "+service);
                    usageId=rows.getLong(1);
                    if(rows.getLong(2)<=0) throw new IllegalStateException("Cache duration must be positive: "+client+" / "+service);
                    if(rows.next()) throw new IllegalStateException("Multiple active service_usage rows: "+client+" / "+service);
                }
            }
            var expressions=new ArrayList<PatternExpression>();
            try(var query=db.prepareStatement("SELECT p.item_path,p.pattern_order FROM request_key_pattern p JOIN cache_definition d ON d.id=p.cache_definition_id WHERE d.service_usage_id=? ORDER BY d.id,p.id")) {
                query.setLong(1,usageId);
                try(var rows=query.executeQuery()) {
                    while(rows.next()) expressions.add(PatternExpression.compile(rows.getNString(1),rows.getObject(2,Integer.class)));
                }
            }
            if(expressions.isEmpty()) throw new IllegalStateException("Missing request_key_pattern: "+client+" / "+service);
            try(var query=db.prepareStatement("SELECT COUNT(*) FROM response_key_pattern p JOIN cache_definition d ON d.id=p.cache_definition_id WHERE d.service_usage_id=?")) {
                query.setLong(1,usageId);
                try(var rows=query.executeQuery()) { rows.next(); if(rows.getInt(1)==0) throw new IllegalStateException("Missing response_key_pattern: "+client+" / "+service); }
            }
            var keys=new LinkedHashMap<String,String>();
            for(Sample sample:samples) {
                try { keys.put(sample.json(),RequestPatternKey.generate(expressions,MAPPER.readTree(sample.json()))); }
                catch(RuntimeException ex) { throw new IllegalStateException("Generated request does not match request_key_pattern: "+client+" / "+service,ex); }
            }
            expected.put(client,keys);
        }
        long count=expected.values().stream().flatMap(keys->keys.values().stream()).distinct().count();
        System.out.println("Request patterns validated for every client; expected distinct cache keys="+count);
        return expected;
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
    static void verifyResponseContent(Connection db,long id,String response,String expectedKey,String service) throws SQLException {
        try(var query=db.prepareStatement("SELECT r.response_content,r.cache_key,e.code FROM response_cache r JOIN service_usage u ON u.id=r.service_usage_id JOIN external_service e ON e.id=u.external_service_id WHERE r.id=?")) {
            query.setLong(1,id);
            try(var rows=query.executeQuery()) {
                if(!rows.next() || response.isBlank() || !response.equals(rows.getNString(1)))
                    throw new IllegalStateException("Response content is missing or differs from HTTP response for cache "+id);
                if(!expectedKey.equals(rows.getNString(2)) || !service.equals(rows.getString(3)))
                    throw new IllegalStateException("Stored cache key or service differs from request_key_pattern for cache "+id+". Restart the backend with the current code and check pattern definitions.");
            }
        }
    }
    static Long latestCacheId(Connection db,String client,String service,String body) throws SQLException {
        try(var query=db.prepareStatement("SELECT TOP (1) response_cache_id FROM request_log WHERE client_system_code=? AND external_service_code=? AND request_content=? ORDER BY query_date DESC,id DESC")) {
            query.setString(1,client);query.setString(2,service);query.setNString(3,body);
            try(var rows=query.executeQuery()) {if(!rows.next()) return null;long id=rows.getLong(1);return rows.wasNull()?null:id;}
        }
    }
}
