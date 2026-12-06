package org.asura.mybatisplus.druid.multi.datasource.samuro.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.spring.activerecord.Model;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serializable;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * <p>
 * 系统公司表
 * </p>
 *
 * @author Rock.Jiang
 * @since 2018-07-24
 */
@Data
@Accessors(chain = true)
@TableName("sys_company")
public class SysCompany extends Model<SysCompany> {

    private static final long serialVersionUID = 1L;

    /**
     * 公司ID
     */
    @TableId(value = "company_id", type = IdType.AUTO)
    private Integer companyId;
    /**
     * 公司编号
     */
    @TableField("company_number")
    private String companyNumber;
    /**
     * 中文名称
     */
    @TableField("chinese_name")
    private String chineseName;
    /**
     * 英文名称
     */
    @TableField("english_name")
    private String englishName;


    @Override
    public Serializable pkVal() {
        return this.companyId;
    }

}
