import unittest
from unittest.mock import patch, call, ANY
import riot_launcher as app


class LauncherTest(unittest.TestCase):
    def test_cloud_restart(self):
        with patch.object(app.sys,"argv",["riot.command","--deepseek"]), patch.dict(app.os.environ,clear=True), \
             patch.object(app,"stored",side_effect=["RGAPI-test","sk-test"]) as read, \
             patch.object(app,"listener",return_value=None), patch.object(app.os,"chdir"), patch.object(app.os,"execv"):
            app.main()
            self.assertEqual(read.call_args_list,[call(app.ITEM),call(app.CLOUD_ITEM)])
            self.assertEqual(app.os.environ["DEEPSEEK_API_KEY"],"sk-test")
            self.assertEqual(app.os.environ["RIOT_API_KEY"],"RGAPI-test")

    def test_check_only(self):
        for code in (200, 404, 401, 403, 429, 500, 302):
            with self.subTest(code=code), patch.object(app.sys,"argv",["riot.command","--check-riot"]), \
                 patch.dict(app.os.environ,clear=True), patch.object(app,"stored",return_value="RGAPI-test"), \
                 patch.object(app.http.client,"HTTPSConnection") as https, patch.object(app,"listener") as listen, \
                 patch("builtins.print") as output:
                conn=https.return_value
                conn.getresponse.return_value.status=code
                if code in (200,404):
                    app.main()
                    message=str(output.call_args)
                else:
                    with self.assertRaises(SystemExit) as error:
                        app.main()
                    message=str(error.exception)
                self.assertIn(str(code),message)
                self.assertNotIn("RGAPI-test",message)
                https.assert_called_once_with("asia.api.riotgames.com",timeout=8,context=ANY)
                self.assertTrue(https.call_args.kwargs["context"].check_hostname)
                conn.request.assert_called_once()
                conn.close.assert_called_once()
                listen.assert_not_called()

    def test_renew_riot_with_cloud(self):
        with patch.object(app.sys,"argv",["riot.command","--deepseek","--renew-riot"]), \
             patch.dict(app.os.environ,clear=True), patch.object(app,"listener",return_value=None), \
             patch.object(app,"credential",side_effect=["RGAPI-new","sk-saved"]) as read, \
             patch.object(app.os,"chdir"), patch.object(app.os,"execv"):
            app.main()
            self.assertEqual(read.call_args_list,[call(True),call(False,cloud=True)])
            self.assertEqual(app.os.environ["RIOT_API_KEY"],"RGAPI-new")
            self.assertEqual(app.os.environ["DEEPSEEK_API_KEY"],"sk-saved")

    def test_cloud_invalid_keeps_service(self):
        with patch.object(app.sys,"argv",["riot.command","--deepseek"]), patch.object(app,"listener",return_value=None), \
             patch.object(app,"credential",side_effect=["RGAPI-test","bad"]), patch.object(app,"stop_previous") as stop:
            with self.assertRaises(SystemExit):
                app.main()
            stop.assert_not_called()

    def test_ownership(self):
        cwd = f"p10\nn{app.ROOT / 'server'}"
        java = "java -cp /tmp/classes:/lib/example.jar riftmind.RiftMind"
        for path, cmd, expected in [(cwd, java, True), ("n/another/server",java,False),
                                    (cwd,"java -jar target/riftmind-6.1.0.jar",True),
                                    (cwd,"/usr/bin/java -jar target/riftmind-6.2.0.jar",True),
                                    (cwd,"java -jar target/riftmind-6.3.0.jar",True),
                                    (cwd,"java -jar target/riftmind-6.4.0.jar",True),
                                    (cwd,"java -jar target/riftmind-6.5.0.jar",True),
                                    (cwd,"java -jar target/riftmind-6.6.0.jar",True),
                                    (cwd,"java -jar target/riftmind-6.7.0.jar",True),
                                    (cwd,"java -jar target/riftmind-7.0.0.jar",True),
                                    (cwd,"java -jar target/riftmind-7.1.0.jar",True),
                                    (cwd,"java -jar target/riftmind-7.2.0.jar",True),
                                    (cwd,"java -jar target/riftmind-7.3.0.jar",True),
                                    (cwd,"java -jar target/riftmind-7.4.0.jar",True),
                                    (cwd,"java -jar target/riftmind-7.5.0.jar",False),
                                    (cwd,"java -jar target/other.jar",False),
                                    (cwd,"/bin/echo java -jar target/riftmind-6.1.0.jar",False),
                                    (cwd,"java -jar target/riftmind-6.1.0.jar --server.port=0",False),
                                    ("n/another/server","java -jar target/riftmind-6.1.0.jar",False),
                                    (cwd,"java -cp x other.App",False)]:
            with patch.object(app,"output",side_effect=[path,cmd]):
                self.assertEqual(app.owned(10),expected)

    def test_replaced_process(self):
        with patch.object(app,"listener",return_value=11), patch.object(app.os,"kill") as kill:
            with self.assertRaises(SystemExit):
                app.stop_previous(10)
            kill.assert_not_called()

    def test_restart_with_saved_key(self):
        with patch.object(app.sys,"argv",["riot.command"]), patch.dict(app.os.environ,clear=True), \
             patch.object(app,"stored",return_value="RGAPI-test"), patch.object(app.os,"chdir"), \
             patch.object(app,"listener",side_effect=[10,10,10,None]), patch.object(app,"owned",return_value=True), \
             patch.object(app.os,"kill") as kill, patch.object(app.os,"execv") as start:
            app.main()
            kill.assert_called_once_with(10,app.signal.SIGTERM)
            start.assert_called_once_with("./start.command",["./start.command","--readonly"])
            self.assertEqual(app.os.environ["RIOT_API_KEY"],"RGAPI-test")

    def test_cancel_before_stop(self):
        with patch.object(app.sys,"argv",["riot.command"]), patch.object(app,"listener",return_value=10), \
             patch.object(app,"owned",return_value=True), patch.object(app,"credential",return_value=""), \
             patch.object(app.os,"kill") as kill:
            with self.assertRaises(SystemExit):
                app.main()
            kill.assert_not_called()

    def test_temporary_key(self):
        with patch("builtins.input",return_value="n"), patch.object(app.getpass,"getpass",return_value="RGAPI-test"), \
             patch.object(app.subprocess,"run") as run:
            self.assertEqual(app.credential(True),"RGAPI-test")
            run.assert_not_called()

    def test_keychain_prompt(self):
        with patch("builtins.input",return_value="y"), patch.object(app,"stored",return_value="RGAPI-test"), \
             patch.object(app.subprocess,"run") as run:
            self.assertEqual(app.credential(True),"RGAPI-test")
            self.assertEqual(run.call_args,call([app.SECURITY,"add-generic-password",*app.ITEM,"-U","-w"],check=True))


if __name__=="__main__":
    unittest.main()
