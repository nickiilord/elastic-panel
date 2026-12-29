import com.elasticpanel.core.model.AuthType;
import com.elasticpanel.core.model.DataSourceConfig;
import com.elasticpanel.core.store.DataSourceStore;

import java.util.List;

/**
 * 向指定的数据目录写入一个指向本地模拟 Elasticsearch 的演示数据源。
 * 用法：java -Delasticpanel.dataDir=<目录> -cp "target/classes;target/lib/*" scripts/SeedDemoData.java
 */
public class SeedDemoData {

    public static void main(String[] args) {
        DataSourceStore store = DataSourceStore.defaultStore();
        DataSourceConfig config = new DataSourceConfig();
        config.setId("demo-local");
        config.setName("本地演示集群");
        config.setUrl("http://127.0.0.1:9200");
        config.setAuthType(AuthType.NONE);
        config.setTimeoutSeconds(15);
        store.saveAll(List.of(config));
        System.out.println("Seeded demo data source into " + store.dataDir());
    }
}
