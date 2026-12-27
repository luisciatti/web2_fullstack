import { useCallback, useEffect, useState } from 'react'
import DiagramCodeLogo from './components/public/DiagramCodeLogo.jsx'
import PublicButton from './components/public/PublicButton.jsx'
import BotaoTema from './tema/BotaoTema.jsx'
import {
    githubDesconectar,
    githubStatus,
} from './api.js'
import './Projetos.css'
import './IntegracoesGitHub.css'

export default function IntegracoesGitHub({ onProjetos, onLogout }) {
    const [status, setStatus] = useState(null)
    const [carregando, setCarregando] = useState(true)
    const [conectando, setConectando] = useState(false)
    const [mensagem, setMensagem] = useState(null)
    const [erro, setErro] = useState('')

    const carregar = useCallback(async () => {
        setCarregando(true)
        setErro('')

        try {
            setStatus(await githubStatus())
        } catch (e) {
            setErro(e instanceof Error ? e.message : 'Falha ao consultar o status do GitHub.')
        } finally {
            setCarregando(false)
        }
    }, [])

    useEffect(() => {
        carregar()
    }, [carregar])

    const conectar = async () => {
        setErro('')
        setMensagem(null)

        try {
            const { url } = await githubAutorizar()

            if (url) window.location.href = url
        } catch (e) {
            setErro(e instanceof Error ? e.message : 'Falha ao iniciar a conexão.')
        }
    }

    const desconectar = async () => {
        setErro('')
        setMensagem(null)

        try {
            await githubDesconectar()
            setStatus((atual) => ({ ...atual, conectado: false, login: null }))
            setMensagem({ tipo: 'ok', texto: 'Conta GitHub desconectada.' })
        } catch (e) {
            setErro(e instanceof Error ? e.message : 'Falha ao desconectar.')
        }
    }

    const conectado = Boolean(status?.conectado)

    return (
        <main className="projects-page">
            <header className="public-header">
                <div className="public-header__inner">
                    <a
                        className="public-header__brand"
                        href="#inicio"
                        aria-label="DiagramCode — início"
                    >
                        <DiagramCodeLogo />
                    </a>

                    <nav className="public-nav" aria-label="Navegação principal">
                        <a href="#projetos" className="public-nav__home">
                            Projetos
                        </a>

                        <BotaoTema />
                        <PublicButton
                            className="projects-header-logout"
                            variant="outline"
                            onClick={onLogout}
                        >
                            Sair
                        </PublicButton>
                    </nav>
                </div>
            </header>

            <div className="projects-content">
                <div className="projects-heading">
                    <div className="projects-heading-text">
                        <p className="projects-eyebrow">INTEGRAÇÕES</p>
                        <h1>GitHub</h1>
                        <p className="projects-subtitle">
                            Publique os artefatos gerados nos seus repositórios e
                            traga o código de volta para o diagrama.
                        </p>
                    </div>

                    <button
                        type="button"
                        className="projects-btn projects-btn-primary projects-new"
                        onClick={onProjetos}
                    >
                        Meus projetos
                    </button>
                </div>

                {carregando && (
                    <div className="projects-empty" role="status">
                        Carregando integração...
                    </div>
                )}

                {!carregando && erro && (
                    <div className="projects-action-error" role="alert">
                        <p>
                            <strong>Algo deu errado.</strong> {erro}
                        </p>

                        <button
                            type="button"
                            className="projects-btn projects-btn-secondary"
                            onClick={carregar}
                        >
                            Tentar novamente
                        </button>
                    </div>
                )}

                {!carregando && !erro && status && (
                    <section className="github-card" aria-label="Conexão GitHub">
                        <div className="github-card__info">
                            <span
                                className={`github-status-badge ${
                                    conectado ? 'github-status-badge--ok' : ''
                                }`}
                            >
                                {conectado ? 'Conectado' : 'Não conectado'}
                            </span>

                            <h2 className="github-card__title">
                                {conectado
                                    ? `Conta: @${status.login}`
                                    : 'Conecte sua conta GitHub'}
                            </h2>

                            <p className="github-card__description">
                                {conectado
                                    ? 'Agora você pode publicar os artefatos de um projeto (push) e sincronizar o código do repositório de volta para a UML.'
                                    : 'Autorize o DiagramCode no GitHub para publicar os projetos gerados e sincronizar alterações de código com o diagrama.'}
                            </p>

                            <ul className="github-card__list">
                                <li>
                                    <strong>Publicar (push):</strong> cria um commit único
                                    com o código Java, pom.xml, diagramas e infraestrutura.
                                </li>
                                <li>
                                    <strong>Sincronizar (pull):</strong> lê os .java do
                                    repositório e atualiza classes, atributos, métodos e
                                    relações da UML.
                                </li>
                            </ul>
                        </div>

                        <div className="github-card__actions">
                            {conectando ? (
                                <button
                                    type="button"
                                    className="projects-btn projects-btn-primary"
                                    disabled
                                    aria-busy="true"
                                >
                                    Conectando...
                                </button>
                            ) : conectado ? (
                                <>
                                    <button
                                        type="button"
                                        className="projects-btn projects-btn-primary"
                                        onClick={onProjetos}
                                    >
                                        Publicar um projeto <span aria-hidden="true">→</span>
                                    </button>

                                    <button
                                        type="button"
                                        className="projects-btn projects-btn-secondary"
                                        onClick={desconectar}
                                    >
                                        Desconectar conta
                                    </button>
                                </>
                            ) : status?.configurado ? (
                                <button
                                    type="button"
                                    className="projects-btn projects-btn-primary"
                                    onClick={conectar}
                                >
                                    Conectar com GitHub
                                </button>
                            ) : (
                                <p className="github-card__aviso">
                                    A integração ainda não foi configurada neste servidor.
                                    Defina <code>GITHUB_CLIENT_ID</code> e{' '}
                                    <code>GITHUB_CLIENT_SECRET</code> nas variáveis de
                                    ambiente (OAuth App em
                                    github.com/settings/developers).
                                </p>
                            )}
                        </div>
                    </section>
                )}

                {mensagem && (
                    <div
                        className={`github-feedback ${
                            mensagem.tipo === 'ok' ? 'github-feedback--ok' : ''
                        }`}
                        role="status"
                    >
                        {mensagem.texto}
                    </div>
                )}

                <p className="projects-footer">
                    O token de acesso é armazenado criptografado e nunca é exposto no
                    navegador.
                </p>
            </div>
        </main>
    )
}
