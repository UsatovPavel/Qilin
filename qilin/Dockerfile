# compile artifact
FROM amd64/gradle AS buildEnv
RUN apt-get install python3 -y
COPY UCFS/ /UCFS/
COPY qilin/ /build/
WORKDIR /build/
RUN ./gradlew clean fatJar

# build image
FROM hdjay2013/jupx:v16
ENV workdir /qilin
WORKDIR $workdir
ENV user root
USER $user
COPY qilin/artifact/benchmarks $workdir/benchmarks
COPY qilin/artifact/util/ $workdir/util/
COPY qilin/artifact/run.py $workdir/
COPY qilin/artifact/qilin.py $workdir/
COPY qilin/artifact/__init__.py $workdir/
COPY --from=buildEnv /build/artifact/Qilin-0.9.9-SNAPSHOT.jar $workdir/
CMD /bin/bash
