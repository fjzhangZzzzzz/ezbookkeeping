package top.fjzhang233.books

import org.json.JSONObject

/** Compare the modify request with a transactions/get response requested with pictures. */
internal fun transactionDifferences(request: JSONObject, row: JSONObject, comparingRows: Boolean = false): List<String> = buildList {
    fun compare(label: String, expected: Any?, actual: Any?) {
        if (expected != actual) add(label)
    }
    fun ids(json: JSONObject, key: String, nestedId: String? = null): List<String> {
        if (json.isNull(key)) return emptyList()
        val values = json.getJSONArray(key)
        return List(values.length()) {
            if (nestedId == null) values.getString(it) else values.getJSONObject(it).getString(nestedId)
        }.sorted()
    }
    check(request.getString("id") == row.getString("id")) { "服务器返回的账单编号不一致，请重新核对" }
    compare("类型", request.getInt("type"), row.getInt("type"))
    compare("分类", request.getString("categoryId"), row.getString("categoryId"))
    compare("时间", request.getLong("time"), row.getLong("time"))
    compare("时区", request.getInt("utcOffset"), row.getInt("utcOffset"))
    compare("账户", request.getString("sourceAccountId"), row.getString("sourceAccountId"))
    compare("金额", request.getLong("sourceAmount"), row.getLong("sourceAmount"))
    if (request.getInt("type") == 4 && row.getInt("type") == 4) {
        compare("转入账户", request.getString("destinationAccountId"), row.getString("destinationAccountId"))
        compare("转入金额", request.getLong("destinationAmount"), row.getLong("destinationAmount"))
    }
    compare("隐藏金额", request.optBoolean("hideAmount"), row.getBoolean("hideAmount"))
    compare("备注", request.optString("comment"), row.getString("comment"))
    check(row.has("tagIds")) { "账单标签读取不完整，请重新核对" }
    compare("标签", ids(request, "tagIds"), ids(row, "tagIds"))
    compare("图片", if (comparingRows) ids(request, "pictures", "pictureId") else ids(request, "pictureIds"), ids(row, "pictures", "pictureId"))
    fun location(json: JSONObject) = if (json.isNull("geoLocation")) null else
        json.getJSONObject("geoLocation").let { it.getDouble("latitude") to it.getDouble("longitude") }
    compare("位置", location(request), location(row))
}
