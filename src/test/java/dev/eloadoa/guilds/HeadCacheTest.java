package dev.eloadoa.guilds;

import java.util.UUID;

final class HeadCacheTest {
    static void run(){
        int before=GuildServiceTest.checks;
        HeadCache<String> cache=new HeadCache<>(2,2,100,10);
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
        long first=cache.begin(a,0);
        GuildServiceTest.yes(first!=0,"skin cache miss starts lookup");
        GuildServiceTest.yes(cache.begin(a,0)==0,"skin cache deduplicates requests");
        long second=cache.begin(b,0);
        GuildServiceTest.yes(second!=0&&cache.begin(c,0)==0,"skin lookup concurrency bounded");
        GuildServiceTest.yes(cache.finish(a,first,"skin-a",1),"skin lookup completes");
        GuildServiceTest.yes(cache.get(a,1).equals("skin-a")&&cache.get(b,1)==null,"skins isolated by UUID");
        GuildServiceTest.yes(cache.begin(a,100)==0&&cache.get(a,100).equals("skin-a"),"cached result reused");
        GuildServiceTest.yes(cache.finish(b,second,null,2),"negative result recorded");
        GuildServiceTest.yes(cache.begin(b,11)==0,"failure cooldown");
        long retry=cache.begin(b,12);
        GuildServiceTest.yes(retry!=0,"failure retries after cooldown");
        cache.remember(b,"authenticated-skin",12);
        GuildServiceTest.yes(!cache.finish(b,retry,"stale",13)&&cache.get(b,13).equals("authenticated-skin"),"online skin supersedes pending lookup");
        cache.remember(c,"skin-c",14);
        GuildServiceTest.yes(cache.get(a,14)==null,"cache capacity bounded");
        GuildServiceTest.yes(cache.get(b,112)==null&&cache.begin(b,112)!=0,"successful skin expires");
        long pending=cache.begin(a,112);
        cache.clear();
        GuildServiceTest.yes(cache.get(c,112)==null&&!cache.finish(a,pending,"late",113),"disable discards cache and stale completions");
        GuildServiceTest.yes(cache.begin(a,113)!=0,"cache usable after clear");
        System.out.println("PASS: "+(GuildServiceTest.checks-before)+" skin cache checks.");
    }
}
