# docker 安装 mysql 8 版本
  
docker 中下载 mysql
  
  	sudo docker pull mysql
  
Starting a MySQL instance:
  
    docker run --name mysql-3306 -p 3306:3306 -e MYSQL_ROOT_PASSWORD=P@ssW0rd -d mysql:8.4
  	docker run --name mysql-3307 -p 3307:3306 -e MYSQL_ROOT_PASSWORD=P@ssW0rd -d mysql:8.4
  	docker run --name mysql-3308 -p 3308:3306 -e MYSQL_ROOT_PASSWORD=P@ssW0rd -d mysql:8.4

> 2026-12-30 校对：`-p 宿主:容器` 右边必须是**容器内**端口，MySQL 在容器里永远监听 3306，
> 所以第二、三个实例要写成 `-p 3307:3306` / `-p 3308:3306`；写成 `3307:3307` 连不上。
> 镜像固定成 `mysql:8.4` 与本仓库 IT 用的版本一致（`mysql:latest` 会随时间跳大版本）。

创建将要映射到容器中的目录以及.cnf文件，然后再创建容器

  	cd /usr/local
  	mkdir -p docker/mysql/conf
  	cd docker/mysql/conf
  	touch my.cnf
  
  	命令格式：mkdir [-p] DirName
  	说明：建立一个子目录。
  	参数：-p 确保目录名称存在，如果目录不存在的就新创建一个。
  
  	docker run --name mysql-3306 -p 3306:3306 -v /usr/local/docker/mysql/conf:/etc/mysql/conf.d -e MYSQL_ROOT_PASSWORD=P@ssW0rd -d mysql:8.4

注：

  	--name                Assign a name to the container
  	--publish , -p        Publish a container’s port(s) to the host
  	--publish-all , -P    Publish all exposed ports to random ports
  	--env , -e            Set environment variables
  	--detach , -d         Run container in background and print container ID
  	--volume , -v         Bind mount a volume
  	--expose              Expose a port or a range of ports

进入容器（容器名是上面 `--name` 起的，不是镜像名）

    docker exec -it mysql-3306 bash

登录mysql

    mysql -u root -p
    ALTER USER 'root'@'localhost' IDENTIFIED BY 'gh321';

添加远程登录用户

    CREATE USER 'rock'@'%' IDENTIFIED BY 'gh321';
    GRANT ALL PRIVILEGES ON *.* TO 'rock'@'%';

> 2026-12-30 校对：`IDENTIFIED WITH mysql_native_password` 在 MySQL 8.4 默认已移除该插件，
> 会报 `Plugin 'mysql_native_password' is not loaded`；直接 `IDENTIFIED BY` 走默认的
> `caching_sha2_password` 即可（Spring Boot 4 的 MySQL 驱动 9.x 支持）。
