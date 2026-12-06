package org.asura.tomcat.exchange.rate;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.entity.UrlEncodedFormEntity;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.message.BasicNameValuePair;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * <p>Description: 获取网页内容类（HttpClient 5 实现）</p>
 *
 * @author Rock Jiang
 * @version 1.1
 * @date 2018/7/3 0003
 */
public class Spider {

    /**
     * GET 请求获取网页内容
     *
     * @param url     目标地址
     * @param charset 响应字符集，为空时按默认字符集解析
     */
    public static String pickData(String url, Charset charset) {
        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpGet httpGet = new HttpGet(url);
            return httpClient.execute(httpGet, response -> {
                HttpEntity entity = response.getEntity();
                return charset == null ? EntityUtils.toString(entity) : EntityUtils.toString(entity, charset);
            });
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * POST 请求提交表单获取中国银行外汇牌价网页内容
     *
     * @param bocCode 牌价代码
     */
    public static String getFromBoc(String bocCode) {
        String url = "http://srh.bankofchina.com/search/whpj/search.jsp";

        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpPost httpPost = new HttpPost(url);
            httpPost.setHeader("Content-type", "application/x-www-form-urlencoded");

            List<NameValuePair> pairs = new ArrayList<>();
            pairs.add(new BasicNameValuePair("pjname", bocCode));
            httpPost.setEntity(new UrlEncodedFormEntity(pairs, StandardCharsets.UTF_8));

            return httpClient.execute(httpPost, response -> EntityUtils.toString(response.getEntity()));
        } catch (Exception e) {
            return null;
        }
    }

    public static void main(String[] args) {
//        String bocResponse = getFromBoc("0");
//        System.out.println("人民币 响应实体字符串：" + bocResponse);

        String responseEntityStr = pickData("https://www.huilv.cc/renminyinhanghuilv.html", Charset.forName("GB2312"));
        System.out.println("中国人民银行人民币汇率中间价网页内容: " + responseEntityStr);
    }
}