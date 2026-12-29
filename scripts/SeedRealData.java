import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.store.DataSourceStore;

import java.util.List;

/**
 * 向指定的数据目录写入测试机数据源（无认证）。
 * 用法：java -Delasticpanel.dataDir=<目录> -cp "target/classes;target/lib/*" scripts/SeedRealData.java
 */
public class SeedRealData {

    public static void main(String[] args) {
        DataSourceStore store = DataSourceStore.defaultStore();
        DataSourceConfig config = new DataSourceConfig();
        config.setId("real-test");
        config.setName("测试机 ES 7.5.1");
        config.setUrl("http://10.30.110.148:9200");
        config.setAuthType(AuthType.NONE);
        config.setTimeoutSeconds(15);
        store.saveAll(List.of(config));
        System.out.println("Seeded real test data source into " + store.dataDir());
    }
}
